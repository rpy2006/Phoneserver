package com.yadaventerprise.phoneserver.service;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;

/**
 * Starts the foreground server service while handling Android 8+ and Android 12+
 * background-start restrictions safely, with bounded deferred retries.
 *
 * Android can still refuse a background foreground-service start during Doze,
 * battery optimization, or OEM restrictions; callers must treat that as a
 * reported failure rather than assuming startup succeeded.
 */
public final class ForegroundStartHelper {

    public static final String EXTRA_USER_INITIATED =
            "com.yadaventerprise.phoneserver.extra.USER_INITIATED";
    public static final String EXTRA_ATTEMPT =
            "com.yadaventerprise.phoneserver.extra.ATTEMPT";

    public static final int MAX_DEFERRED_ATTEMPTS = 5;
    public static final long FIRST_DEFERRED_DELAY_MS = 10_000L;
    public static final long MAX_DEFERRED_DELAY_MS = 120_000L;

    public static final int MAX_CONSECUTIVE_START_FAILURES = 3;
    public static final long START_FAILURE_COOLDOWN_MS = 60_000L;

    private static final int REQUEST_DEFERRED_START = 9301;

    private ForegroundStartHelper() {
    }

    public static final class StartResult {
        public final boolean accepted;
        public final boolean blockedBySystem;
        public final String error;

        private StartResult(boolean accepted, boolean blockedBySystem, String error) {
            this.accepted = accepted;
            this.blockedBySystem = blockedBySystem;
            this.error = error == null ? "" : error;
        }

        public static StartResult ok() {
            return new StartResult(true, false, "");
        }

        public static StartResult blocked(String error) {
            return new StartResult(false, true, SystemLogSanitizer.sanitize(error));
        }

        public static StartResult failed(String error) {
            return new StartResult(false, false, SystemLogSanitizer.sanitize(error));
        }
    }

    public static StartResult startServer(Context context, boolean userInitiated) {
        return start(context, ServerService.ACTION_START, userInitiated);
    }

    public static StartResult start(Context context, String action, boolean userInitiated) {
        if (context == null) return StartResult.failed("No application context");
        Intent intent = new Intent(context.getApplicationContext(), ServerService.class);
        intent.setAction(action == null ? ServerService.ACTION_START : action);
        return start(context, intent, userInitiated);
    }

    public static StartResult start(Context context, Intent intent, boolean userInitiated) {
        if (context == null || intent == null) return StartResult.failed("No service intent");
        Context app = context.getApplicationContext();
        intent.setClass(app, ServerService.class);
        intent.putExtra(EXTRA_USER_INITIATED, userInitiated);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent);
            } else {
                app.startService(intent);
            }
            ForegroundServiceStateStore store = ForegroundServiceStateStore.get(app);
            ForegroundServiceState state = store.get();
            state.lastStartAttemptMillis = System.currentTimeMillis();
            store.save(state);
            return StartResult.ok();
        } catch (Exception e) {
            boolean blocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && e instanceof android.app.ForegroundServiceStartNotAllowedException;
            String message = SystemLogSanitizer.sanitize(
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            if (blocked) {
                message = "Android blocked the background foreground-service start; "
                        + "open PhoneServer to start the server (" + message + ")";
            }
            Log.w("ForegroundStartHelper", "could not start ServerService", e);
            ForegroundServiceStateStore store = ForegroundServiceStateStore.get(app);
            ForegroundServiceState state = store.get();
            long now = System.currentTimeMillis();
            state.lastStartErrorMillis = now;
            state.lastStartError = message;
            state.status = ForegroundServiceState.STATUS_FAILED;
            if (blocked) state.lastForegroundBlockedMillis = now;
            store.save(state);
            return blocked ? StartResult.blocked(message) : StartResult.failed(message);
        }
    }

    public static StartResult stopServer(Context context) {
        if (context == null) return StartResult.failed("No application context");
        Context app = context.getApplicationContext();
        cancelDeferredStart(app);
        Intent intent = new Intent(app, ServerService.class);
        intent.setAction(ServerService.ACTION_STOP);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent);
            } else {
                app.startService(intent);
            }
            return StartResult.ok();
        } catch (Exception e) {
            Log.w("ForegroundStartHelper", "could not stop ServerService", e);
            return StartResult.failed(e.getMessage());
        }
    }

    /** Exponential backoff for deferred boot/background start attempts. */
    public static long delayForAttempt(int attempt) {
        int clamped = Math.max(1, Math.min(MAX_DEFERRED_ATTEMPTS, attempt));
        long delay = FIRST_DEFERRED_DELAY_MS;
        for (int i = 1; i < clamped; i++) {
            delay *= 2L;
            if (delay >= MAX_DEFERRED_DELAY_MS) return MAX_DEFERRED_DELAY_MS;
        }
        return Math.min(delay, MAX_DEFERRED_DELAY_MS);
    }

    public static boolean shouldThrottleAutomaticStart(Context context) {
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        return state.consecutiveStartFailures >= MAX_CONSECUTIVE_START_FAILURES
                && (System.currentTimeMillis() - state.lastStartErrorMillis) < START_FAILURE_COOLDOWN_MS;
    }

    /** Schedules a bounded best-effort retry when an automatic start was refused. */
    public static void scheduleDeferredStart(Context context, int attempt) {
        scheduleDeferredStartAt(context, attempt, delayForAttempt(attempt));
    }

    public static void scheduleDeferredStartAt(Context context, int attempt, long delayMs) {
        if (context == null || attempt < 1 || attempt > MAX_DEFERRED_ATTEMPTS) return;
        Context app = context.getApplicationContext();
        if (!ContentStore.getServerDesiredRunning(app)) return;
        AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;
        long safeDelay = Math.max(FIRST_DEFERRED_DELAY_MS / 2, Math.min(delayMs, MAX_DEFERRED_DELAY_MS));
        long at = System.currentTimeMillis() + safeDelay;
        try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, deferredPendingIntent(app, attempt));
        } catch (SecurityException e) {
            Log.w("ForegroundStartHelper", "could not schedule exact deferred start", e);
            try {
                alarmManager.set(AlarmManager.RTC_WAKEUP, at, deferredPendingIntent(app, attempt));
            } catch (RuntimeException ignored) {
                // Never crash boot/watchdog receivers for a best-effort retry.
            }
        } catch (RuntimeException e) {
            Log.w("ForegroundStartHelper", "could not schedule deferred start", e);
        }
    }

    public static void cancelDeferredStart(Context context) {
        if (context == null) return;
        AlarmManager alarmManager = (AlarmManager) context.getApplicationContext()
                .getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            try {
                alarmManager.cancel(deferredPendingIntent(context.getApplicationContext(), 1));
            } catch (RuntimeException ignored) {
            }
        }
    }

    public static void recordBootAttempt(Context context, StartResult result) {
        ForegroundServiceStateStore store = ForegroundServiceStateStore.get(context);
        ForegroundServiceState state = store.get();
        long now = System.currentTimeMillis();
        state.lastBootAttemptMillis = now;
        if (result != null && !result.accepted) {
            state.bootBlockedCount++;
            state.status = ForegroundServiceState.STATUS_FAILED;
            state.lastStartError = SystemLogSanitizer.sanitize(result.error);
            state.lastStartErrorMillis = now;
        }
        store.save(state);
    }

    private static PendingIntent deferredPendingIntent(Context context, int attempt) {
        Intent intent = new Intent(context, DeferredServerStartReceiver.class);
        intent.setAction(DeferredServerStartReceiver.ACTION_DEFERRED_START);
        intent.putExtra(EXTRA_ATTEMPT, attempt);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_DEFERRED_START, intent, flags);
    }
}
