package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.system.WakeLockState;
import com.yadaventerprise.phoneserver.data.system.WakeLockStateStore;

/**
 * Applies the user-configured partial wake-lock policy while {@link ServerService}
 * runs. Every acquisition uses an explicit bounded timeout and is renewed
 * periodically; user Stop and service teardown always release the lock.
 *
 * A partial wake lock only keeps the CPU awake for this process. It does not
 * keep the screen on, bypass Doze/App Standby, or override manufacturer battery
 * restrictions.
 */
public final class WakeLockManager {

    public static final String WAKE_LOCK_TAG = "PhoneServer::ServerLock";
    private static final long MIN_RENEW_INTERVAL_MS = 30_000L;
    private static final long MAX_RENEW_INTERVAL_MS = 5 * 60_000L;

    private static volatile PowerManager.WakeLock wakeLock;
    private static final Object LOCK = new Object();

    private WakeLockManager() {
    }

    /** Renewal runs at half the configured timeout, capped between 30s and 5 minutes. */
    public static long computeRenewIntervalMs(int timeoutMinutes) {
        long timeoutMs = AutomationSettings.clampWakeLockTimeoutMinutes(timeoutMinutes) * 60_000L;
        return Math.max(MIN_RENEW_INTERVAL_MS, Math.min(timeoutMs / 2, MAX_RENEW_INTERVAL_MS));
    }

    /** Applies the current settings. Returns true if a partial wake lock is currently held. */
    public static boolean applyPolicy(Context context) {
        Context app = context.getApplicationContext();
        AutomationSettings settings = AutomationSettingsStore.get(app).get();
        if (!settings.wakeLockEnabled) {
            release(app);
            WakeLockState state = WakeLockStateStore.get(app).get();
            state.lastEnabled = false;
            state.lastTimeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(settings.wakeLockTimeoutMinutes);
            WakeLockStateStore.get(app).save(state);
            return false;
        }
        return acquireOrRenew(app, settings);
    }

    private static boolean acquireOrRenew(Context app, AutomationSettings settings) {
        int timeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(settings.wakeLockTimeoutMinutes);
        long timeoutMs = timeoutMinutes * 60_000L;
        synchronized (LOCK) {
            WakeLockState state = WakeLockStateStore.get(app).get();
            state.lastEnabled = true;
            state.lastTimeoutMinutes = timeoutMinutes;
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm == null) {
                    throw new IllegalStateException("PowerManager unavailable");
                }
                if (wakeLock == null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
                    wakeLock.setReferenceCounted(false);
                }
                boolean wasHeld = wakeLock.isHeld();
                if (wasHeld) {
                    wakeLock.release();
                }
                wakeLock.acquire(timeoutMs);
                long now = System.currentTimeMillis();
                if (!wasHeld) {
                    state.acquireCount++;
                    state.lastAcquireMillis = now;
                }
                state.held = true;
                state.lastRenewMillis = now;
                state.lastError = "";
                WakeLockStateStore.get(app).save(state);
                return true;
            } catch (RuntimeException e) {
                String message = SystemLogSanitizer.sanitize(
                        e.getMessage() == null ? "Wake lock could not be acquired" : e.getMessage());
                state.held = false;
                state.failureCount++;
                state.lastError = message;
                WakeLockStateStore.get(app).save(state);
                Log.w("WakeLockManager", "could not acquire wake lock", e);
                return false;
            }
        }
    }

    /** Releases any held wake lock and records the release in diagnostics. */
    public static void release(Context context) {
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            boolean released = false;
            PowerManager.WakeLock lock = wakeLock;
            if (lock != null) {
                try {
                    if (lock.isHeld()) {
                        lock.release();
                        released = true;
                    }
                } catch (RuntimeException e) {
                    Log.w("WakeLockManager", "could not release wake lock", e);
                }
            }
            WakeLockState state = WakeLockStateStore.get(app).get();
            state.held = false;
            if (released) state.lastReleaseMillis = System.currentTimeMillis();
            WakeLockStateStore.get(app).save(state);
        }
    }

    public static boolean isHeld() {
        PowerManager.WakeLock lock = wakeLock;
        try {
            return lock != null && lock.isHeld();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
