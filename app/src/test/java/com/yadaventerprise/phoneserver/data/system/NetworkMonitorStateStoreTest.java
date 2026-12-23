package com.yadaventerprise.phoneserver.data.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 2: network/reconnection diagnostics persist safely and backoff is bounded. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NetworkMonitorStateStoreTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        NetworkMonitorStateStore.reset();
    }

    @Test
    public void savesAndReloadsSanitizedState() {
        NetworkMonitorState state = new NetworkMonitorState();
        state.lastNetworkType = "wifi";
        state.lastNetworkStatus = "available";
        state.reconnectAttemptCount = 2;
        state.reconnectFailureCount = 1;
        state.reconnectPaused = true;
        state.lastReconnectError = "Authorization: Bearer secretToken pw=myPass";
        NetworkMonitorStateStore.get(context).save(state);

        NetworkMonitorStateStore.reset();
        NetworkMonitorState reloaded = NetworkMonitorStateStore.get(context).get();
        assertEquals("wifi", reloaded.lastNetworkType);
        assertEquals("available", reloaded.lastNetworkStatus);
        assertEquals(2, reloaded.reconnectAttemptCount);
        assertEquals(1, reloaded.reconnectFailureCount);
        assertTrue(reloaded.reconnectPaused);
        assertFalse(reloaded.lastReconnectError.contains("secretToken"));
        assertFalse(reloaded.lastReconnectError.contains("myPass"));
        assertTrue(reloaded.lastReconnectError.contains("[redacted]"));
    }

    @Test
    public void backoffGrowsExponentiallyAndIsCapped() {
        assertEquals(10_000L, com.yadaventerprise.phoneserver.service.NetworkMonitor.computeBackoffDelayMs(10, 1));
        assertEquals(20_000L, com.yadaventerprise.phoneserver.service.NetworkMonitor.computeBackoffDelayMs(10, 2));
        assertEquals(40_000L, com.yadaventerprise.phoneserver.service.NetworkMonitor.computeBackoffDelayMs(10, 3));
        assertEquals(120_000L, com.yadaventerprise.phoneserver.service.NetworkMonitor.computeBackoffDelayMs(10, 10));
        assertEquals(5_000L, com.yadaventerprise.phoneserver.service.NetworkMonitor.computeBackoffDelayMs(1, 1));
    }

    @Test
    public void reconnectionSettingsClampToSafeBounds() {
        AutomationSettings s = new AutomationSettings();
        assertTrue(s.autoReconnectEnabled);
        assertTrue(s.networkMonitoringEnabled);
        assertTrue(s.notifyTransfers);
        s.reconnectMaxAttempts = 99;
        s.reconnectBaseDelaySeconds = 0;
        AutomationSettingsStore.get(context).save(s);
        AutomationSettingsStore.reset();
        AutomationSettings reloaded = AutomationSettingsStore.get(context).get();
        assertEquals(10, reloaded.reconnectMaxAttempts);
        assertEquals(5, reloaded.reconnectBaseDelaySeconds);

        reloaded.reconnectMaxAttempts = -2;
        reloaded.reconnectBaseDelaySeconds = 9999;
        AutomationSettingsStore.get(context).save(reloaded);
        assertEquals(1, AutomationSettingsStore.get(context).get().reconnectMaxAttempts);
        assertEquals(300, AutomationSettingsStore.get(context).get().reconnectBaseDelaySeconds);
    }
}
