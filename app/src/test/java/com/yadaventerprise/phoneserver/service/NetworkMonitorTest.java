package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorState;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 2: network availability changes trigger bounded, preference-respecting reconnects. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NetworkMonitorTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Shadows.shadowOf((Application) context).clearStartedServices();
        AutomationSettingsStore.reset();
        NetworkMonitorStateStore.reset();
        com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore.reset();
        AutomationSettings defaults = new AutomationSettings();
        AutomationSettingsStore.get(context).save(defaults);
        ContentStore.setStartOnBoot(context, false);
        ContentStore.setServerDesiredRunning(context, false);
        ForegroundStartHelper.cancelDeferredStart(context);
    }

    @Test
    public void lostEventRecordsStatusWithoutStartingServer() {
        ContentStore.setServerDesiredRunning(context, true);
        NetworkMonitor.handleChange(context, "lost");
        NetworkMonitorState state = NetworkMonitorStateStore.get(context).get();
        assertEquals("lost", state.lastNetworkStatus);
        assertTrue(state.lastChangeMillis > 0);
        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());
    }

    @Test
    public void availableEventRequestsStartWhenDesiredAndNotRunning() {
        ContentStore.setServerDesiredRunning(context, true);
        NetworkMonitor.handleChange(context, "available");
        Intent started = Shadows.shadowOf((Application) context).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.ACTION_START, started.getAction());
        NetworkMonitorState state = NetworkMonitorStateStore.get(context).get();
        assertEquals(1, state.reconnectAttemptCount);
        assertTrue(state.lastReconnectAttemptMillis > 0);
    }

    @Test
    public void availableEventDoesNothingWhenServerNotDesired() {
        NetworkMonitor.handleChange(context, "available");
        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());
        assertEquals(0, NetworkMonitorStateStore.get(context).get().reconnectAttemptCount);
    }

    @Test
    public void reconnectStopsAfterConfiguredMaxAttempts() {
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        s.reconnectMaxAttempts = 2;
        AutomationSettingsStore.get(context).save(s);
        ContentStore.setServerDesiredRunning(context, true);

        NetworkMonitor.handleChange(context, "available");
        assertNotNull(Shadows.shadowOf((Application) context).getNextStartedService());
        NetworkMonitor.handleChange(context, "available");
        assertNotNull(Shadows.shadowOf((Application) context).getNextStartedService());
        NetworkMonitor.handleChange(context, "available");
        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());

        NetworkMonitorState state = NetworkMonitorStateStore.get(context).get();
        assertEquals(2, state.reconnectAttemptCount);
        assertTrue(state.reconnectPaused);
        assertFalse(state.lastReconnectError.isEmpty());
    }

    @Test
    public void disabledAutoReconnectDoesNotDispatchStart() {
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        s.autoReconnectEnabled = false;
        AutomationSettingsStore.get(context).save(s);
        ContentStore.setServerDesiredRunning(context, true);

        NetworkMonitor.handleChange(context, "available");
        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());
    }
}
