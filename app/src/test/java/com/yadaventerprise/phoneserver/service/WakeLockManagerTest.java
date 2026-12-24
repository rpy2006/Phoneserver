package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.WakeLockState;
import com.yadaventerprise.phoneserver.data.system.WakeLockStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 3: wake-lock policy is bounded, configurable, released on stop, and sanitized. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WakeLockManagerTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        WakeLockManager.release(context);
        AutomationSettingsStore.reset();
        WakeLockStateStore.reset();
        AutomationSettingsStore.get(context).save(new AutomationSettings());
    }

    @Test
    public void timeoutAndRenewIntervalAreBounded() {
        assertEquals(1, AutomationSettings.clampWakeLockTimeoutMinutes(-5));
        assertEquals(240, AutomationSettings.clampWakeLockTimeoutMinutes(9999));
        assertEquals(30, AutomationSettings.clampWakeLockTimeoutMinutes(30));
        assertEquals(30_000L, WakeLockManager.computeRenewIntervalMs(1));
        assertEquals(5 * 60_000L, WakeLockManager.computeRenewIntervalMs(240));
        assertEquals(5 * 60_000L, WakeLockManager.computeRenewIntervalMs(30));
    }

    @Test
    public void enabledPolicyAcquiresAndReleaseClearsHeldState() {
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        s.wakeLockEnabled = true;
        s.wakeLockTimeoutMinutes = 45;
        AutomationSettingsStore.get(context).save(s);

        assertTrue(WakeLockManager.applyPolicy(context));
        assertTrue(WakeLockManager.isHeld());
        WakeLockState state = WakeLockStateStore.get(context).get();
        assertTrue(state.held);
        assertTrue(state.lastEnabled);
        assertEquals(45, state.lastTimeoutMinutes);
        assertEquals(1, state.acquireCount);
        assertTrue(state.lastAcquireMillis > 0);

        WakeLockManager.release(context);
        assertFalse(WakeLockManager.isHeld());
        state = WakeLockStateStore.get(context).get();
        assertFalse(state.held);
        assertTrue(state.lastReleaseMillis > 0);
    }

    @Test
    public void disabledPolicyNeverAcquiresAndReleasesExistingLock() {
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        s.wakeLockEnabled = true;
        AutomationSettingsStore.get(context).save(s);
        assertTrue(WakeLockManager.applyPolicy(context));

        s.wakeLockEnabled = false;
        AutomationSettingsStore.get(context).save(s);
        assertFalse(WakeLockManager.applyPolicy(context));
        assertFalse(WakeLockManager.isHeld());
        WakeLockState state = WakeLockStateStore.get(context).get();
        assertFalse(state.held);
        assertFalse(state.lastEnabled);
    }

    @Test
    public void settingsPersistClampedPolicyAndStateSanitizesErrors() {
        AutomationSettings s = new AutomationSettings();
        s.wakeLockEnabled = false;
        s.wakeLockTimeoutMinutes = 9999;
        AutomationSettingsStore.get(context).save(s);
        AutomationSettingsStore.reset();
        AutomationSettings reloaded = AutomationSettingsStore.get(context).get();
        assertFalse(reloaded.wakeLockEnabled);
        assertEquals(240, reloaded.wakeLockTimeoutMinutes);

        WakeLockState state = new WakeLockState();
        state.lastError = "Authorization: Bearer secretToken pw=myPass";
        WakeLockStateStore.get(context).save(state);
        WakeLockStateStore.reset();
        WakeLockState persisted = WakeLockStateStore.get(context).get();
        assertFalse(persisted.lastError.contains("secretToken"));
        assertFalse(persisted.lastError.contains("myPass"));
        assertTrue(persisted.lastError.contains("[redacted]"));
    }
}
