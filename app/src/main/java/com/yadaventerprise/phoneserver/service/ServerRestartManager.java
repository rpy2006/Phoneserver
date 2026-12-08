package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ServerRestartState;
import com.yadaventerprise.phoneserver.data.system.ServerRestartStore;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthResult;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryEntry;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Coordinates safe, non-duplicate server restarts using the existing ServerService
 * lifecycle and integrates restart progress/health with Server Watchdog.
 */
public final class ServerRestartManager {

    public static final String EXTRA_RESTART_ID = "restart_id";
    public static final String EXTRA_RESTART_ACTOR = "restart_actor";
    public static final String EXTRA_RESTART_SOURCE = "restart_source";

    public static final long DEFAULT_COOLDOWN_MS = 10_000L;
    public static final long GRACEFUL_STOP_WAIT_MS = 1_500L;

    private static final AtomicBoolean RESTART_IN_PROGRESS = new AtomicBoolean(false);
    private static final Object COORDINATION_LOCK = new Object();
    private static final ExecutorService RESTART_EXECUTOR =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "PhoneServer-Restart");
                t.setDaemon(true);
                return t;
            });

    private static volatile long cooldownMs = DEFAULT_COOLDOWN_MS;
    private static volatile long lastCompletedAtMillis = 0L;

    public interface HealthChecker {
        WatchdogHealthResult check();
    }

    public static final class RequestResult {
        public final boolean accepted;
        public final int httpStatus;
        public final String message;
        public final ServerRestartState state;

        RequestResult(boolean accepted, int httpStatus, String message, ServerRestartState state) {
            this.accepted = accepted;
            this.httpStatus = httpStatus;
            this.message = message;
            this.state = state;
        }
    }

    private ServerRestartManager() {
    }

    public static boolean isRestartInProgress() {
        return RESTART_IN_PROGRESS.get();
    }

    public static boolean isRestartInProgress(Context context) {
        if (RESTART_IN_PROGRESS.get()) return true;
        if (context == null) return false;
        return ServerRestartStore.get(context).get().inProgress;
    }

    /** Reserves a restart slot if none is active and cooldown has elapsed. */
    public static RequestResult requestRestart(Context context, String actor, String source) {
        Context app = context.getApplicationContext();
        synchronized (COORDINATION_LOCK) {
            ServerRestartStore store = ServerRestartStore.get(app);
            ServerRestartState current = store.get();
            long now = System.currentTimeMillis();

            if (RESTART_IN_PROGRESS.get()) {
                return new RequestResult(false, 409,
                        "A server restart is already in progress", current);
            }
            if (lastCompletedAtMillis > 0 && (now - lastCompletedAtMillis) < cooldownMs) {
                long waitSec = Math.max(1L, (cooldownMs - (now - lastCompletedAtMillis) + 999L) / 1000L);
                return new RequestResult(false, 429,
                        "Restart cooldown active; retry in " + waitSec + "s", current);
            }

            RESTART_IN_PROGRESS.set(true);
            current.status = ServerRestartState.STATUS_STOPPING;
            current.inProgress = true;
            current.restartId = UUID.randomUUID().toString().substring(0, 12);
            current.progressMessage = "Restart scheduled; preparing graceful shutdown";
            current.lastRestartRequestMillis = now;
            current.lastRestartActor = actor == null ? "system" : SystemLogSanitizer.sanitize(actor);
            current.lastRestartSource = source == null ? "local" : SystemLogSanitizer.sanitize(source);
            current.lastRestartError = "";
            store.save(current);

            return new RequestResult(true, 200, "Server restart initiated", current);
        }
    }

    /** Dispatches the reserved restart to ServerService. */
    public static void dispatchServiceRestart(Context context, ServerRestartState reserved) {
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, ServerService.class);
        intent.setAction(ServerService.ACTION_RESTART);
        if (reserved != null) {
            intent.putExtra(EXTRA_RESTART_ID, reserved.restartId);
            intent.putExtra(EXTRA_RESTART_ACTOR, reserved.lastRestartActor);
            intent.putExtra(EXTRA_RESTART_SOURCE, reserved.lastRestartSource);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent);
        } else {
            app.startService(intent);
        }
    }

    /**
     * Called by ServerService when ACTION_RESTART arrives. Runs the safe restart
     * asynchronously so the Android main thread is never blocked.
     */
    public static void executeAsync(Context context, String restartId, String actor, String source,
                                    Runnable stopFn, Runnable startFn) {
        Context app = context.getApplicationContext();
        synchronized (COORDINATION_LOCK) {
            ServerRestartState current = ServerRestartStore.get(app).get();
            boolean matchesReserved = restartId != null && !restartId.isEmpty()
                    && restartId.equals(current.restartId) && RESTART_IN_PROGRESS.get();
            if (!matchesReserved) {
                if (RESTART_IN_PROGRESS.get()) {
                    // Duplicate restart intent while one is already executing.
                    return;
                }
                RESTART_IN_PROGRESS.set(true);
                current.status = ServerRestartState.STATUS_STOPPING;
                current.inProgress = true;
                current.restartId = UUID.randomUUID().toString().substring(0, 12);
                current.progressMessage = "Stopping new requests and active operations";
                current.lastRestartRequestMillis = System.currentTimeMillis();
                current.lastRestartActor = actor == null ? "system" : SystemLogSanitizer.sanitize(actor);
                current.lastRestartSource = source == null ? "local" : SystemLogSanitizer.sanitize(source);
                current.lastRestartError = "";
                ServerRestartStore.get(app).save(current);
            }
        }

        RESTART_EXECUTOR.submit(() -> executeSafeRestart(app, stopFn, startFn, WatchdogHealthProbe::check));
    }

    /** Executes the full safe restart sequence synchronously on the caller thread. */
    public static ServerRestartState executeSafeRestart(Context context,
                                                      Runnable stopFn,
                                                      Runnable startFn,
                                                      HealthChecker healthChecker) {
        Context app = context.getApplicationContext();
        ServerRestartStore store = ServerRestartStore.get(app);
        ServerRestartState state = store.get();
        RESTART_IN_PROGRESS.set(true);

        try {
            // Brief yield so an in-flight HTTP restart response can flush cleanly.
            SystemClock.sleep(150);

            updateProgress(store, state, ServerRestartState.STATUS_STOPPING,
                    "Stopping new requests and finishing active operations");
            if (stopFn != null) stopFn.run();

            updateProgress(store, state, ServerRestartState.STATUS_RESTARTING,
                    "Releasing ports and restarting server lifecycle");
            if (startFn != null) startFn.run();

            updateProgress(store, state, ServerRestartState.STATUS_VERIFYING,
                    "Verifying server health after restart");
            WatchdogHealthResult health = verifyHealthWithRetry(healthChecker);
            long completedAt = System.currentTimeMillis();

            if (health != null && health.healthy) {
                state.status = ServerRestartState.STATUS_COMPLETED;
                state.inProgress = false;
                state.progressMessage = "Server restarted and verified healthy";
                state.lastRestartCompletedMillis = completedAt;
                state.lastRestartSuccess = true;
                state.lastRestartError = "";
                store.save(state);
                lastCompletedAtMillis = completedAt;

                updateWatchdogHealthy(app, health, completedAt, state.lastRestartSource);
                SystemEventStore.get(app).info("server",
                        "Safe restart completed (" + state.lastRestartSource + " / " + state.lastRestartActor + ")");
                SystemNotifier.serverRestarted(app, true, null);
                return state;
            }

            String err = health == null ? "Health check returned no result"
                    : SystemLogSanitizer.sanitize(health.message);
            markFailed(app, store, state, completedAt, err, health);
            return state;
        } catch (Exception e) {
            String err = SystemLogSanitizer.sanitize(
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            markFailed(app, store, state, System.currentTimeMillis(), err, null);
            return state;
        } finally {
            RESTART_IN_PROGRESS.set(false);
        }
    }

    private static WatchdogHealthResult verifyHealthWithRetry(HealthChecker checker) {
        if (checker == null) return WatchdogHealthResult.unhealthy(false, "No health checker");
        WatchdogHealthResult result = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            result = checker.check();
            if (result != null && result.healthy) return result;
            if (attempt < 2) SystemClock.sleep(250);
        }
        return result;
    }

    private static void markFailed(Context app, ServerRestartStore store, ServerRestartState state,
                                   long completedAt, String error, WatchdogHealthResult health) {
        state.status = ServerRestartState.STATUS_FAILED;
        state.inProgress = false;
        state.progressMessage = "Restart failed: " + error;
        state.lastRestartCompletedMillis = completedAt;
        state.lastRestartSuccess = false;
        state.lastRestartError = error;
        store.save(state);
        lastCompletedAtMillis = completedAt;

        WatchdogStateStore wdStore = WatchdogStateStore.get(app);
        WatchdogState wd = wdStore.get();
        wd.status = WatchdogState.STATUS_UNHEALTHY;
        wd.lastCheckMillis = completedAt;
        wd.lastFailureMillis = completedAt;
        wd.consecutiveFailures++;
        wd.lastMessage = "Restart health check failed";
        wd.lastError = error;
        wdStore.save(wd);

        WatchdogHistoryEntry entry = new WatchdogHistoryEntry();
        entry.time = completedAt;
        entry.event = WatchdogHistoryEntry.EVENT_FAILURE;
        entry.success = false;
        entry.message = "Safe restart verification failed";
        entry.error = error;
        entry.latencyMillis = health == null ? 0 : health.latencyMillis;
        entry.serverRunning = health != null && health.processRunning;
        entry.desiredRunning = ContentStore.getServerDesiredRunning(app);
        WatchdogHistoryStore.get(app).append(entry);

        SystemEventStore.get(app).error("server", "Safe restart failed: " + error);
        SystemNotifier.serverRestarted(app, false, error);
    }

    private static void updateWatchdogHealthy(Context app, WatchdogHealthResult health,
                                              long now, String source) {
        WatchdogRecovery.cancel(app);
        WatchdogStateStore wdStore = WatchdogStateStore.get(app);
        WatchdogState wd = wdStore.get();
        wd.status = WatchdogState.STATUS_HEALTHY;
        wd.lastCheckMillis = now;
        wd.lastHealthyMillis = now;
        wd.lastHeartbeatMillis = now;
        wd.lastRecoveryMillis = now;
        wd.lastLatencyMillis = health.latencyMillis;
        wd.lastMessage = "Healthy after " + (source == null || source.isEmpty() ? "manual" : source) + " restart";
        wd.lastError = "";
        wd.consecutiveFailures = 0;
        wd.retryAttempt = 0;
        wd.nextRetryMillis = 0;
        wdStore.save(wd);

        WatchdogHistoryEntry entry = new WatchdogHistoryEntry();
        entry.time = now;
        entry.event = WatchdogHistoryEntry.EVENT_RECOVERED;
        entry.success = true;
        entry.message = wd.lastMessage;
        entry.error = "";
        entry.latencyMillis = health.latencyMillis;
        entry.serverRunning = true;
        entry.desiredRunning = ContentStore.getServerDesiredRunning(app);
        WatchdogHistoryStore.get(app).append(entry);
    }

    private static void updateProgress(ServerRestartStore store, ServerRestartState state,
                                       String status, String message) {
        state.status = status;
        state.inProgress = true;
        state.progressMessage = message;
        store.save(state);
    }

    public static JSONObject getStatusJson(Context context) throws Exception {
        ServerRestartState state = ServerRestartStore.get(context).get();
        JSONObject json = state.toJson();
        json.put("serverRunning", ServerService.isServerRunning());
        json.put("httpsRunning", ServerService.isHttpsRunning());
        json.put("port", ServerService.PORT);
        json.put("uptimeMillis", ServerService.getUptimeMillis());
        json.put("watchdogStatus", WatchdogStateStore.get(context).get().status);
        return json;
    }

    /** Clears in-memory coordination state and sets cooldown (for unit tests). */
    public static void resetForTesting(long testCooldownMs) {
        synchronized (COORDINATION_LOCK) {
            RESTART_IN_PROGRESS.set(false);
            lastCompletedAtMillis = 0L;
            cooldownMs = Math.max(0L, testCooldownMs);
        }
    }
}
