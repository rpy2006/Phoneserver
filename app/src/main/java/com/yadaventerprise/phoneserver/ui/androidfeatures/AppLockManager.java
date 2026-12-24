package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import com.yadaventerprise.phoneserver.data.system.AppLockState;
import com.yadaventerprise.phoneserver.data.system.AppLockStateStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;

/**
 * Opt-in local UI lock using {@link BiometricPrompt} with device-credential fallback.
 *
 * <p>This gate protects access to the app UI on this device only. It never replaces
 * server-side HTTP authentication, does not encrypt files, and does not send any
 * biometric result or device credential to the server. When enabled authenticators
 * disappear (for example, all biometrics and the screen lock are removed), the lock
 * fails open so the owner is not permanently locked out of their own data.
 */
public final class AppLockManager {

    private static volatile boolean unlockedInProcess = false;
    private static volatile long lastUnlockedElapsedRealtime = -1L;
    private static volatile long lastInteractionElapsedRealtime = -1L;

    public interface AuthCallback {
        void onAuthenticated();

        void onFailed(String sanitizedError);

        void onCancelled();
    }

    private AppLockManager() {
    }

    /** Test hook: resets the in-process lock state to its cold-start value (locked). */
    public static synchronized void resetForTests() {
        unlockedInProcess = false;
        lastUnlockedElapsedRealtime = -1L;
        lastInteractionElapsedRealtime = -1L;
    }

    /**
     * Authenticator set supported by androidx.biometric 1.1.0 across API 24-34.
     * API 28 and 29 reject BIOMETRIC_STRONG | DEVICE_CREDENTIAL, so weak biometric
     * plus device credential is used below Android 11.
     */
    public static int allowedAuthenticators() {
        return allowedAuthenticators(Build.VERSION.SDK_INT);
    }

    public static int allowedAuthenticators(int sdkInt) {
        if (sdkInt >= Build.VERSION_CODES.R) {
            return BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        }
        return BiometricManager.Authenticators.BIOMETRIC_WEAK
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    }

    public static boolean canAuthenticate(Context context) {
        if (context == null) return false;
        try {
            return BiometricManager.from(context).canAuthenticate(allowedAuthenticators())
                    == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String describeAvailability(Context context) {
        if (context == null) return "Local authentication is unavailable.";
        int result;
        try {
            result = BiometricManager.from(context).canAuthenticate(allowedAuthenticators());
        } catch (RuntimeException e) {
            return "Local authentication is unavailable on this device.";
        }
        switch (result) {
            case BiometricManager.BIOMETRIC_SUCCESS:
                return "Biometrics or your secure screen lock (PIN, pattern, or password) can unlock the app.";
            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
                return "No biometric hardware found. Set a secure screen lock (PIN, pattern, or password) to use device-credential unlock.";
            case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE:
                return "Biometric hardware is currently unavailable; your screen lock can still be used if configured.";
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                return "No biometric or secure screen lock enrolled. Add one in Android Settings before enabling the app lock.";
            case BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED:
                return "A biometric security update is required before unlocking.";
            case BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED:
                return "This Android version does not support local biometric authentication.";
            default:
                return "Local authentication status is unknown; set a secure screen lock in Android Settings.";
        }
    }

    public static BiometricPrompt.PromptInfo buildPromptInfo(String title, String subtitle) {
        return new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(allowedAuthenticators())
                .setConfirmationRequired(false)
                .build();
    }

    public static void authenticate(FragmentActivity activity, String title, String subtitle,
                                    AuthCallback callback) {
        if (activity == null || callback == null) return;
        if (!canAuthenticate(activity)) {
            recordFailedUnlock(activity, describeAvailability(activity));
            callback.onFailed(describeAvailability(activity));
            return;
        }
        try {
            BiometricPrompt prompt = new BiometricPrompt(activity,
                    ContextCompat.getMainExecutor(activity),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            onUnlocked(activity);
                            callback.onAuthenticated();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            String message = errString == null ? "Authentication error" : errString.toString();
                            if (errorCode == BiometricPrompt.ERROR_USER_CANCELED
                                    || errorCode == BiometricPrompt.ERROR_CANCELED
                                    || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                                callback.onCancelled();
                            } else {
                                String safe = SystemLogSanitizer.sanitize(message);
                                recordFailedUnlock(activity, safe);
                                callback.onFailed(safe);
                            }
                        }

                        @Override
                        public void onAuthenticationFailed() {
                            callback.onFailed("Biometric not recognized; try again or use your screen lock");
                        }
                    });
            prompt.authenticate(buildPromptInfo(title, subtitle));
        } catch (RuntimeException e) {
            String safe = SystemLogSanitizer.sanitize(
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            recordFailedUnlock(activity, safe);
            callback.onFailed(safe);
        }
    }

    /** True when MainActivity should present the local unlock prompt. */
    public static boolean shouldPromptUnlock(Context context) {
        return shouldPromptUnlock(context, SystemClock.elapsedRealtime());
    }

    public static synchronized boolean shouldPromptUnlock(Context context, long elapsedRealtime) {
        if (context == null) return false;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (!settings.appLockEnabled) {
            unlockedInProcess = true;
            return false;
        }
        // Fail open if no authenticator is available, and record why for diagnostics.
        if (!canAuthenticate(context)) {
            unlockedInProcess = true;
            String reason = describeAvailability(context);
            AppLockState state = AppLockStateStore.get(context).get();
            state.lastEnabled = true;
            state.lastTimeoutMinutes = settings.appLockTimeoutMinutes;
            if (!reason.equals(state.lastError)) {
                state.lastError = SystemLogSanitizer.sanitize(reason);
                AppLockStateStore.get(context).save(state);
            }
            return false;
        }
        AppLockState state = AppLockStateStore.get(context).get();
        state.lastEnabled = true;
        state.lastTimeoutMinutes = settings.appLockTimeoutMinutes;
        AppLockStateStore.get(context).save(state);

        if (!unlockedInProcess) {
            lockNow(context, "");
            return true;
        }
        long timeoutMs = AutomationSettings.clampAppLockTimeoutMinutes(settings.appLockTimeoutMinutes) * 60_000L;
        long lastActive = Math.max(lastUnlockedElapsedRealtime, lastInteractionElapsedRealtime);
        if (lastActive > 0 && (elapsedRealtime - lastActive) >= timeoutMs) {
            lockNow(context, "");
            return true;
        }
        return false;
    }

    public static synchronized void noteInteraction() {
        noteInteraction(SystemClock.elapsedRealtime());
    }

    public static synchronized void noteInteraction(long elapsedRealtime) {
        if (unlockedInProcess) lastInteractionElapsedRealtime = elapsedRealtime;
    }

    public static synchronized void onUnlocked(Context context) {
        onUnlocked(context, SystemClock.elapsedRealtime());
    }

    public static synchronized void onUnlocked(Context context, long elapsedRealtime) {
        unlockedInProcess = true;
        lastUnlockedElapsedRealtime = elapsedRealtime;
        lastInteractionElapsedRealtime = elapsedRealtime;
        if (context == null) return;
        AppLockState state = AppLockStateStore.get(context).get();
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        state.lastEnabled = settings.appLockEnabled;
        state.lastTimeoutMinutes = settings.appLockTimeoutMinutes;
        state.lastUnlockMillis = System.currentTimeMillis();
        state.unlockCount++;
        state.lastError = "";
        AppLockStateStore.get(context).save(state);
    }

    public static synchronized void lockNow(Context context) {
        lockNow(context, "");
    }

    public static synchronized void lockNow(Context context, String reason) {
        unlockedInProcess = false;
        lastUnlockedElapsedRealtime = -1L;
        lastInteractionElapsedRealtime = -1L;
        if (context == null) return;
        AppLockState state = AppLockStateStore.get(context).get();
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        state.lastEnabled = settings.appLockEnabled;
        state.lastTimeoutMinutes = settings.appLockTimeoutMinutes;
        state.lastLockMillis = System.currentTimeMillis();
        state.lockCount++;
        state.lastError = SystemLogSanitizer.sanitize(reason == null ? "" : reason);
        AppLockStateStore.get(context).save(state);
    }

    public static synchronized void setEnabled(Context context, boolean enabled, int timeoutMinutes) {
        if (context == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        settings.appLockEnabled = enabled;
        settings.appLockTimeoutMinutes = AutomationSettings.clampAppLockTimeoutMinutes(timeoutMinutes);
        AutomationSettingsStore.get(context).save(settings);

        AppLockState state = AppLockStateStore.get(context).get();
        state.lastEnabled = enabled;
        state.lastTimeoutMinutes = settings.appLockTimeoutMinutes;
        state.lastError = "";
        AppLockStateStore.get(context).save(state);

        if (!enabled) {
            unlockedInProcess = true;
            lastInteractionElapsedRealtime = SystemClock.elapsedRealtime();
        } else if (!unlockedInProcess) {
            lastUnlockedElapsedRealtime = -1L;
            lastInteractionElapsedRealtime = -1L;
        }
    }

    public static void recordFailedUnlock(Context context, String error) {
        if (context == null) return;
        AppLockState state = AppLockStateStore.get(context).get();
        state.failedUnlockCount++;
        state.lastError = SystemLogSanitizer.sanitize(error == null ? "" : error);
        AppLockStateStore.get(context).save(state);
    }

    public static boolean isUnlockedInProcess() {
        return unlockedInProcess;
    }
}
