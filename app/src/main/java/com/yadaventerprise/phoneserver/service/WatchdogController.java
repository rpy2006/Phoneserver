package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.util.Log;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogCheckOutcome;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthResult;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryEntry;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogRetryPolicy;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettings;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import java.util.concurrent.atomic.AtomicBoolean;

/** Central watchdog check used by both the alarm receiver and manual dashboard checks. */
public final class WatchdogController {

    private static final AtomicBoolean CHECK_RUNNING = new AtomicBoolean(false);

    private WatchdogController() {
    }

    public static WatchdogCheckOutcome runCheck(Context context) {
        Context app = context.getApplicationContext();
        WatchdogStateStore stateStore = WatchdogStateStore.get(app);
        WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
        WatchdogState current = stateStore.get();
        if (!CHECK_RUNNING.compareAndSet(false, true)) {
            return new WatchdogCheckOutcome(current, null, true, "A health check is already running");
        }

        try {
            if (!settings.monitoringEnabled) {
                current.status = WatchdogState.STATUS_DISABLED;
                current.lastMessage = "Monitoring is disabled";
                current.nextRetryMillis = 0;
                current.retryAttempt = 0;
                stateStore.save(current);
                ServerWatchdog.cancel(app);
                return new WatchdogCheckOutcome(current, null, false, "Monitoring disabled");
            }

            boolean desired = ContentStore.getServerDesiredRunning(app);
            if (!desired) {
                current.status = WatchdogState.STATUS_STOPPED;
                current.lastMessage = "Server stopped by user";
                current.consecutiveFailures = 0;
                current.retryAttempt = 0;
                current.nextRetryMillis = 0;
                current.lastError = "";
                stateStore.save(current);
                return new WatchdogCheckOutcome(current, null, false, "Server is stopped by user");
            }

            WatchdogHealthResult health = WatchdogHealthProbe.check();
            long now = System.currentTimeMillis();
            current.lastCheckMillis = now;
            current.lastLatencyMillis = health.latencyMillis;
            WatchdogHistoryStore history = WatchdogHistoryStore.get(app);

            if (health.healthy) {
                boolean wasUnhealthy = current.consecutiveFailures > 0
                        || WatchdogState.STATUS_RECOVERING.equals(current.status)
                        || WatchdogState.STATUS_WAITING_RETRY.equals(current.status)
                        || WatchdogState.STATUS_RECOVERY_FAILED.equals(current.status);
                boolean firstCheck = WatchdogState.STATUS_IDLE.equals(current.status)
                        || WatchdogState.STATUS_DISABLED.equals(current.status);
                current.status = WatchdogState.STATUS_HEALTHY;
                current.lastHealthyMillis = now;
                current.lastHeartbeatMillis = now;
                current.lastMessage = health.message;
                current.lastError = "";
                current.consecutiveFailures = 0;
                current.retryAttempt = 0;
                current.nextRetryMillis = 0;
                if (wasUnhealthy) {
                    current.successfulRecoveries++;
                    current.lastRecoveryMillis = now;
                    history.append(historyEntry(WatchdogHistoryEntry.EVENT_RECOVERED,
                            true, "Server is healthy again", "", health, now, desired));
                    SystemNotifier.watchdogRecovered(app);
                } else if (firstCheck) {
                    history.append(historyEntry(WatchdogHistoryEntry.EVENT_CHECK,
                            true, "Server is healthy", "", health, now, desired));
                }
                WatchdogRecovery.cancel(app);
            } else {
                boolean firstFailure = current.consecutiveFailures == 0
                        || WatchdogState.STATUS_HEALTHY.equals(current.status)
                        || WatchdogState.STATUS_IDLE.equals(current.status)
                        || WatchdogState.STATUS_STOPPED.equals(current.status);
                current.consecutiveFailures++;
                current.lastFailureMillis = now;
                current.lastMessage = health.message;
                current.lastError = SystemLogSanitizer.sanitize(health.message);
                history.append(historyEntry(WatchdogHistoryEntry.EVENT_FAILURE,
                        false, health.message, health.message, health, now, desired));
                if (firstFailure) SystemNotifier.watchdogFailure(app, health.message);
                if (settings.autoRecoveryEnabled && !ServerService.isServerRunning()) {
                    startRecoveryAttempt(app, current, settings, history, 1, "Recovery started after health failure");
                } else if (!settings.autoRecoveryEnabled) {
                    current.status = WatchdogState.STATUS_UNHEALTHY;
                } else {
                    current.status = WatchdogState.STATUS_UNHEALTHY;
                }
            }
            stateStore.save(current);
            return new WatchdogCheckOutcome(current, health, false, current.lastMessage);
        } catch (Exception e) {
            Log.w("WatchdogController", "health check failed", e);
            String detail = SystemLogSanitizer.sanitize(e.getMessage());
            current.status = WatchdogState.STATUS_UNHEALTHY;
            current.lastCheckMillis = System.currentTimeMillis();
            current.lastMessage = "Health check error";
            current.lastError = detail;
            stateStore.save(current);
            return new WatchdogCheckOutcome(current, null, false, detail);
        } finally {
            CHECK_RUNNING.set(false);
        }
    }

    public static WatchdogCheckOutcome runRecoveryAttempt(Context context, int attempt, boolean manual) {
        Context app = context.getApplicationContext();
        WatchdogStateStore stateStore = WatchdogStateStore.get(app);
        WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
        WatchdogState state = stateStore.get();
        WatchdogHistoryStore history = WatchdogHistoryStore.get(app);
        if (!ContentStore.getServerDesiredRunning(app)) {
            state.status = WatchdogState.STATUS_STOPPED;
            state.lastMessage = "Server stopped by user";
            state.retryAttempt = 0;
            state.nextRetryMillis = 0;
            WatchdogRecovery.cancel(app);
            stateStore.save(state);
            return new WatchdogCheckOutcome(state, null, true, "Server stopped by user");
        }
        if (!settings.autoRecoveryEnabled && !manual) {
            state.status = WatchdogState.STATUS_UNHEALTHY;
            state.lastMessage = "Automatic recovery is disabled";
            WatchdogRecovery.cancel(app);
            stateStore.save(state);
            return new WatchdogCheckOutcome(state, null, true, state.lastMessage);
        }
        if (ServerService.isServerRunning()) {
            return runCheck(app);
        }
        startRecoveryAttempt(app, state, settings, history, attempt, "Recovery attempt " + attempt + " started");
        stateStore.save(state);
        return new WatchdogCheckOutcome(state, null, false, state.lastMessage);
    }

    private static void startRecoveryAttempt(Context app, WatchdogState state,
                                             WatchdogSettings settings,
                                             WatchdogHistoryStore history,
                                             int attempt, String reason) {
        if (ServerService.isServerRunning()) return;
        long now = System.currentTimeMillis();
        state.status = WatchdogState.STATUS_RECOVERING;
        state.retryAttempt = attempt;
        state.recoveryAttempts++;
        state.lastAttemptMillis = now;
        state.nextRetryMillis = 0;
        state.lastMessage = reason;
        WatchdogHistoryEntry started = historyEntry(WatchdogHistoryEntry.EVENT_RECOVERY_STARTED,
                false, reason, "", null, now, ContentStore.getServerDesiredRunning(app));
        started.attempt = attempt;
        started.maxRetries = settings.maxRetries;
        history.append(started);
        SystemNotifier.watchdogRecoveryStarted(app, attempt, settings.maxRetries);

        sendStartAction(app);
        SystemClock.sleep(1500);
        WatchdogHealthResult after = WatchdogHealthProbe.check();
        if (after.healthy) {
            state.status = WatchdogState.STATUS_HEALTHY;
            state.lastHealthyMillis = System.currentTimeMillis();
            state.lastHeartbeatMillis = state.lastHealthyMillis;
            state.lastRecoveryMillis = state.lastHealthyMillis;
            state.lastMessage = "Recovered on attempt " + attempt;
            state.lastError = "";
            state.consecutiveFailures = 0;
            state.retryAttempt = 0;
            state.nextRetryMillis = 0;
            state.successfulRecoveries++;
            WatchdogRecovery.cancel(app);
            history.append(historyEntry(WatchdogHistoryEntry.EVENT_RECOVERED,
                    true, state.lastMessage, "", after, state.lastHealthyMillis, true));
            SystemNotifier.watchdogRecovered(app);
            return;
        }

        state.lastError = SystemLogSanitizer.sanitize(after.message);
        state.lastLatencyMillis = after.latencyMillis;
        if (WatchdogRetryPolicy.hasAttemptsLeft(attempt, settings.maxRetries)) {
            long delay = WatchdogRetryPolicy.delayForAttempt(attempt);
            state.status = WatchdogState.STATUS_WAITING_RETRY;
            state.retryAttempt = attempt;
            state.nextRetryMillis = System.currentTimeMillis() + delay;
            state.lastMessage = "Recovery attempt " + attempt + " failed, retrying in "
                    + (delay / 1000) + "s";
            WatchdogRecovery.scheduleRetry(app, attempt, settings.maxRetries);
        } else {
            state.status = WatchdogState.STATUS_RECOVERY_FAILED;
            state.retryAttempt = attempt;
            state.nextRetryMillis = 0;
            state.failedRecoveries++;
            state.lastMessage = "Recovery failed after " + attempt + " attempts";
            WatchdogRecovery.cancel(app);
            WatchdogHistoryEntry failed = historyEntry(WatchdogHistoryEntry.EVENT_RECOVERY_FAILED,
                    false, state.lastMessage, after.message, after, System.currentTimeMillis(), true);
            failed.attempt = attempt;
            failed.maxRetries = settings.maxRetries;
            history.append(failed);
            SystemNotifier.watchdogRecoveryFailed(app, state.lastMessage);
        }
    }

    private static void sendStartAction(Context app) {
        Intent start = new Intent(app, ServerService.class);
        start.setAction(ServerService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(start);
        } else {
            app.startService(start);
        }
    }

    private static WatchdogHistoryEntry historyEntry(String event, boolean success,
                                                      String message, String error,
                                                      WatchdogHealthResult health,
                                                      long now, boolean desired) {
        WatchdogHistoryEntry entry = new WatchdogHistoryEntry();
        entry.time = now;
        entry.event = event;
        entry.success = success;
        entry.message = message;
        entry.error = error;
        entry.latencyMillis = health == null ? 0 : health.latencyMillis;
        entry.serverRunning = health != null && health.processRunning;
        entry.desiredRunning = desired;
        return entry;
    }
}
