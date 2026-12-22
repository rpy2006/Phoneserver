package com.yadaventerprise.phoneserver.data.modules.notifications;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.json.JSONObject;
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
public class NotificationHubModuleTest {

    @Before
    public void setUp() {
        NotificationHubStore.reset();
    }

    @Test
    public void severityFilterRespectsFloorAndEnabledFlag() {
        NotificationHubConfig config = new NotificationHubConfig();
        assertTrue(config.allows(NotificationHubConfig.SEVERITY_INFO));
        assertTrue(config.allows(NotificationHubConfig.SEVERITY_CRITICAL));
        config.minSeverity = NotificationHubConfig.SEVERITY_WARNING;
        assertFalse(config.allows(NotificationHubConfig.SEVERITY_INFO));
        assertTrue(config.allows(NotificationHubConfig.SEVERITY_WARNING));
        assertTrue(config.allows(NotificationHubConfig.SEVERITY_CRITICAL));
        config.enabled = false;
        assertFalse(config.allows(NotificationHubConfig.SEVERITY_CRITICAL));
    }

    @Test
    public void configRoundTripsAndClamps() throws Exception {
        NotificationHubConfig config = NotificationHubConfig.fromJson(new JSONObject()
                .put("enabled", false)
                .put("localEnabled", false)
                .put("webhookEnabled", true)
                .put("systemEventsEnabled", false)
                .put("minSeverity", "bogus")
                .put("maxHistory", 99999));
        assertFalse(config.enabled);
        assertFalse(config.localEnabled);
        assertTrue(config.webhookEnabled);
        assertFalse(config.systemEventsEnabled);
        assertEquals(NotificationHubConfig.SEVERITY_INFO, config.minSeverity);
        assertEquals(NotificationHubConfig.MAX_HISTORY, config.maxHistory);
        NotificationHubConfig copy = NotificationHubConfig.copy(config);
        assertEquals(config.maxHistory, copy.maxHistory);
        assertEquals(config.minSeverity, copy.minSeverity);
    }

    @Test
    public void entrySanitizesAndRoundTrips() throws Exception {
        NotificationHubEntry entry = NotificationHubEntry.create("e-1", 123,
                "hub.test", "Test title", "api_key=SECRET", "warning");
        assertEquals("Test title", entry.title);
        assertFalse(entry.message.contains("SECRET"));
        assertEquals(NotificationHubConfig.SEVERITY_WARNING, entry.severity);
        NotificationHubEntry copy = NotificationHubEntry.fromJson(new JSONObject(entry.toJson().toString()));
        assertEquals(entry.title, copy.title);
        assertEquals(entry.event, copy.event);
        assertEquals(entry.severity, copy.severity);
    }

    @Test
    public void historyIsBoundedAndClearable() throws Exception {
        NotificationHubStore store = NotificationHubStore.get(RuntimeEnvironment.getApplication());
        store.clearHistory();
        NotificationHubConfig config = store.getConfig();
        config.maxHistory = NotificationHubConfig.MIN_HISTORY;
        store.saveConfig(config);
        for (int i = 0; i < NotificationHubConfig.MIN_HISTORY + 10; i++) {
            store.append(NotificationHubEntry.create("e-" + i, i, "hub.test",
                    "Title " + i, "message", "info"), config.maxHistory);
        }
        List<NotificationHubEntry> history = store.history(100);
        assertEquals(NotificationHubConfig.MIN_HISTORY, history.size());
        assertEquals("e-" + (NotificationHubConfig.MIN_HISTORY + 9), history.get(0).id);
        assertEquals(3, store.history(3).size());
        store.clearHistory();
        assertTrue(store.history(10).isEmpty());
        assertNull(NotificationHubEntry.fromJson(null));
    }
}
