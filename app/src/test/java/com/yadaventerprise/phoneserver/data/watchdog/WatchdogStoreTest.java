package com.yadaventerprise.phoneserver.data.watchdog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WatchdogStoreTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        WatchdogSettingsStore.reset();
        WatchdogStateStore.reset();
        WatchdogHistoryStore.reset();
        AutomationSettingsStore.reset();
        AutomationSettingsStore.get(context).save(new AutomationSettings());
    }

    @Test
    public void settingsRoundTripAndClamp() {
        WatchdogSettings settings = WatchdogSettingsStore.get(context).get();
        settings.monitoringEnabled = false;
        settings.autoRecoveryEnabled = false;
        settings.monitoringIntervalMinutes = 9999;
        settings.maxRetries = 99;
        settings.notifyFailures = false;
        WatchdogSettingsStore.get(context).save(settings);

        WatchdogSettingsStore.reset();
        WatchdogSettings copy = WatchdogSettingsStore.get(context).get();
        assertFalse(copy.monitoringEnabled);
        assertFalse(copy.autoRecoveryEnabled);
        assertEquals(WatchdogSettings.MAX_INTERVAL_MINUTES, copy.monitoringIntervalMinutes);
        assertEquals(WatchdogSettings.MAX_RETRIES, copy.maxRetries);
        assertFalse(copy.notifyFailures);
    }

    @Test
    public void stateRoundTrip() {
        WatchdogState state = WatchdogStateStore.get(context).get();
        state.status = WatchdogState.STATUS_WAITING_RETRY;
        state.consecutiveFailures = 2;
        state.successfulRecoveries = 3;
        state.failedRecoveries = 1;
        state.retryAttempt = 2;
        state.nextRetryMillis = 12345L;
        state.lastMessage = "retrying";
        WatchdogStateStore.get(context).save(state);

        WatchdogStateStore.reset();
        WatchdogState copy = WatchdogStateStore.get(context).get();
        assertEquals(WatchdogState.STATUS_WAITING_RETRY, copy.status);
        assertEquals(2, copy.consecutiveFailures);
        assertEquals(3, copy.successfulRecoveries);
        assertEquals(1, copy.failedRecoveries);
        assertEquals(2, copy.retryAttempt);
        assertEquals(12345L, copy.nextRetryMillis);
        assertEquals("retrying", copy.lastMessage);
    }

    @Test
    public void historyIsBoundedAndNewestFirst() {
        WatchdogHistoryStore store = WatchdogHistoryStore.get(context);
        for (int i = 0; i < 205; i++) {
            WatchdogHistoryEntry entry = new WatchdogHistoryEntry();
            entry.time = i;
            entry.event = WatchdogHistoryEntry.EVENT_CHECK;
            entry.message = "entry-" + i;
            store.append(entry);
        }
        List<WatchdogHistoryEntry> list = store.list();
        assertEquals(200, list.size());
        assertEquals("entry-204", list.get(0).message);
        assertEquals(5, store.list(5).size());
    }
}
