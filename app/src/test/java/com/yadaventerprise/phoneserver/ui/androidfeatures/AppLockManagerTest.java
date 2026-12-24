package com.yadaventerprise.phoneserver.ui.androidfeatures;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import androidx.biometric.BiometricPrompt;
import com.yadaventerprise.phoneserver.data.system.AppLockState;
import com.yadaventerprise.phoneserver.data.system.AppLockStateStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowBiometricManager;

/** Phase 4: opt-in local biometric app lock policy, timeouts, and sanitized diagnostics. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AppLockManagerTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AppLockStateStore.reset();
        AutomationSettingsStore.reset();
        ForegroundServiceStateStore.reset();
        ControlSurfaceStateStore.reset();
        AppLockManager.resetForTests();
        AutomationSettingsStore.get(context).save(new AutomationSettings());
        biometricAvailable(true);
    }

    private static void biometricAvailable(boolean available) {
        BiometricManager manager = RuntimeEnvironment.getApplication()
                .getSystemService(BiometricManager.class);
        if (manager == null) {
            throw new IllegalStateException("BiometricManager system service unavailable in Robolectric");
        }
        ShadowBiometricManager shadow = org.robolectric.shadow.api.Shadow.extract(manager);
        shadow.setCanAuthenticate(available);
    }

    @Test
    public void settingsDefaultOffAndTimeoutIsClampedAndPersisted() {
        AutomationSettings defaults = AutomationSettingsStore.get(context).get();
        assertFalse(defaults.appLockEnabled);
        assertEquals(5, defaults.appLockTimeoutMinutes);
        assertEquals(1, AutomationSettings.clampAppLockTimeoutMinutes(-5));
        assertEquals(60, AutomationSettings.clampAppLockTimeoutMinutes(9999));

        AutomationSettings saved = new AutomationSettings();
        saved.appLockEnabled = true;
        saved.appLockTimeoutMinutes = 9999;
        AutomationSettingsStore.get(context).save(saved);
        AutomationSettingsStore.reset();
        AutomationSettings reloaded = AutomationSettingsStore.get(context).get();
        assertTrue(reloaded.appLockEnabled);
        assertEquals(60, reloaded.appLockTimeoutMinutes);
    }

    @Test
    public void authenticatorsIncludeDeviceCredentialOnAllSupportedSdks() {
        int strong = androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG;
        int weak = androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK;
        int credential = androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        assertEquals(strong | credential, AppLockManager.allowedAuthenticators(30));
        assertEquals(strong | credential, AppLockManager.allowedAuthenticators(34));
        assertEquals(weak | credential, AppLockManager.allowedAuthenticators(24));
        assertEquals(weak | credential, AppLockManager.allowedAuthenticators(28));
        assertEquals(weak | credential, AppLockManager.allowedAuthenticators(29));

        BiometricPrompt.PromptInfo info = AppLockManager.buildPromptInfo("Unlock", "Local only");
        assertNotNull(info);
        assertEquals("Unlock", info.getTitle().toString());
        assertEquals(strong | credential, info.getAllowedAuthenticators());
        assertTrue(android.text.TextUtils.isEmpty(info.getNegativeButtonText()));
    }

    @Test
    public void disabledLockNeverPromptsAndColdStartLocksWhenEnabled() {
        assertFalse(AppLockManager.shouldPromptUnlock(context, 1_000L));
        assertTrue(AppLockManager.isUnlockedInProcess());

        AppLockManager.setEnabled(context, true, 1);
        AppLockManager.resetForTests();
        assertTrue(AppLockManager.shouldPromptUnlock(context, 1_000L));
        assertFalse(AppLockManager.isUnlockedInProcess());
        assertEquals(1, AppLockStateStore.get(context).get().lockCount);
    }

    @Test
    public void inactivityTimeoutRelocksAndInteractionExtendsSession() {
        AppLockManager.setEnabled(context, true, 1);
        assertTrue(AppLockManager.shouldPromptUnlock(context, 1_000L));
        AppLockManager.onUnlocked(context, 1_000L);
        assertFalse(AppLockManager.shouldPromptUnlock(context, 60_999L));

        // Re-lock after 1 minute of inactivity.
        assertTrue(AppLockManager.shouldPromptUnlock(context, 61_000L));
        AppLockManager.onUnlocked(context, 61_000L);
        AppLockManager.noteInteraction(120_000L);
        assertFalse(AppLockManager.shouldPromptUnlock(context, 179_999L));
        assertTrue(AppLockManager.shouldPromptUnlock(context, 180_000L));
    }

    @Test
    public void failsOpenWhenNoAuthenticatorsAreAvailable() {
        AppLockManager.setEnabled(context, true, 5);
        biometricAvailable(false);
        assertFalse(AppLockManager.shouldPromptUnlock(context, 1_000L));
        assertTrue(AppLockManager.isUnlockedInProcess());
        assertFalse(AppLockStateStore.get(context).get().lastError.isEmpty());
        assertFalse(AppLockManager.canAuthenticate(context));
    }

    @Test
    public void lockNowAndDisableUpdatePersistedDiagnostics() {
        AppLockManager.setEnabled(context, true, 5);
        AppLockManager.onUnlocked(context, 1_000L);
        AppLockManager.lockNow(context);
        assertFalse(AppLockManager.isUnlockedInProcess());
        AppLockState state = AppLockStateStore.get(context).get();
        assertTrue(state.lockCount >= 1);
        assertTrue(state.lastLockMillis > 0);

        AppLockManager.setEnabled(context, false, 5);
        assertFalse(AppLockManager.shouldPromptUnlock(context, 1_000L));
        assertTrue(AppLockManager.isUnlockedInProcess());
    }

    @Test
    public void lockStatePersistsSanitizedErrorsAndClampedCounts() {
        AppLockState state = new AppLockState();
        state.lastError = "Authorization: Bearer secretToken pw=myPass";
        state.lockCount = -4;
        state.unlockCount = 9;
        state.failedUnlockCount = 2;
        AppLockStateStore.get(context).save(state);
        AppLockStateStore.reset();

        AppLockState persisted = AppLockStateStore.get(context).get();
        assertEquals(0, persisted.lockCount);
        assertEquals(9, persisted.unlockCount);
        assertEquals(2, persisted.failedUnlockCount);
        assertFalse(persisted.lastError.contains("secretToken"));
        assertFalse(persisted.lastError.contains("myPass"));
        assertTrue(persisted.lastError.contains("[redacted]"));
    }
}
