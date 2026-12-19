package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Brute-force limits are persistent, enforced and explainable. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AbuseControlTest {

    private static final String IP = "198.51.100.20";
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AbuseCounterStore.reset();
        IpBlockStore.reset();
        SecurityEventStore.reset();
        SecuritySettingsStore.reset();
        IntrusionDetector.resetForTests(context);

        SecuritySettings settings = SecuritySettingsStore.get(context).get();
        settings.failedLoginThreshold = 3;
        settings.failedLoginWindowMinutes = 10;
        settings.suspiciousPathThreshold = 3;
        settings.blockDurationMinutes = 15;
        settings.autoBlockEnabled = true;
        settings.authFailureAlerts = false;
        settings.suspiciousActivityAlerts = false;
        SecuritySettingsStore.get(context).save(settings);
    }

    @Test
    public void bruteForceStreakSurvivesRestartAndBlocksAtThreshold() {
        assertFalse(IntrusionDetector.recordAuthFailure(context, IP, "POST", "/remote/auth/login",
                "remote login rejected"));
        assertFalse(IntrusionDetector.recordAuthFailure(context, IP, "POST", "/remote/auth/login",
                "remote login rejected"));

        // Simulate a process restart: in-memory state is gone, persisted counters remain.
        AbuseCounterStore.reset();
        IntrusionDetector.resetForTests();

        assertTrue(IntrusionDetector.recordAuthFailure(context, IP, "POST", "/remote/auth/login",
                "remote login rejected"));
        assertTrue(IpBlockStore.get(context).isBlocked(IP));
        assertEquals(0, AbuseCounterStore.get(context).count(
                AbuseCounterStore.CATEGORY_AUTH, IP, 10L * 60L * 1000L));
    }

    @Test
    public void blockedEventExplainsWhyItWasRaised() {
        for (int i = 0; i < 3; i++) {
            IntrusionDetector.recordAuthFailure(context, IP, "POST", "/remote/auth/login",
                    "remote login rejected");
        }
        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_AUTH_FAILURE;
        List<SecurityEvent> events = SecurityEventStore.get(context).read(query);

        assertFalse(events.isEmpty());
        SecurityEvent event = events.get(0);
        assertTrue(event.detail.contains("3 failures in 10 min"));
        assertTrue(event.detail.contains("threshold 3"));
        assertTrue(event.detail.contains("IP auto-blocked"));
        assertEquals(SecurityEvent.SEVERITY_HIGH, event.severity);
        assertTrue(event.autoBlocked);
        assertFalse(event.alerted);
    }

    @Test
    public void suspiciousProbesAlsoUsePersistentCounters() {
        IntrusionDetector.recordSuspicious(context, IP, "GET", "/.env", "probe");
        AbuseCounterStore.reset();
        IntrusionDetector.recordSuspicious(context, IP, "GET", "/.git/config", "probe");
        IntrusionDetector.recordSuspicious(context, IP, "GET", "/wp-admin", "probe");

        assertTrue(IpBlockStore.get(context).isBlocked(IP));
        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_SUSPICIOUS_PATH;
        List<SecurityEvent> events = SecurityEventStore.get(context).read(query);
        assertFalse(events.isEmpty());
        assertTrue(events.get(0).detail.contains("3 suspicious requests"));
    }

    @Test
    public void loopbackIsNeverCountedOrBlocked() {
        for (int i = 0; i < 10; i++) {
            assertFalse(IntrusionDetector.recordAuthFailure(context, "127.0.0.1", "POST",
                    "/remote/auth/login", "local test"));
        }
        assertFalse(IpBlockStore.get(context).isBlocked("127.0.0.1"));
        assertEquals(0, AbuseCounterStore.get(context).activeKeys(10L * 60L * 1000L));
    }
}
