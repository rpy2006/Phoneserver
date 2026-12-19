package com.yadaventerprise.phoneserver.ui.security;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Threat monitor reports real counters and never exposes secret material. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ThreatMonitorActivityTest {

    @Before
    public void setUp() {
        SecurityEventStore.reset();
        SecuritySettingsStore.reset();
        SecuritySettings settings = SecuritySettingsStore.get(RuntimeEnvironment.getApplication()).get();
        settings.authFailureAlerts = true;
        settings.suspiciousActivityAlerts = false;
        settings.alertMinimumSeverity = SecurityEvent.SEVERITY_HIGH;
        settings.maxAlertsPerHour = 7;
        SecuritySettingsStore.get(RuntimeEnvironment.getApplication()).save(settings);
    }

    @Test
    public void rendersPolicyAndRealEventCountsWithoutSecrets() {
        SecurityEvent event = new SecurityEvent();
        event.time = System.currentTimeMillis();
        event.type = SecurityEvent.TYPE_AUTH_FAILURE;
        event.severity = SecurityEvent.SEVERITY_HIGH;
        event.ip = "203.0.113.60";
        event.detail = "remote login rejected";
        SecurityEventStore.get(RuntimeEnvironment.getApplication()).append(event);

        ThreatMonitorActivity activity = Robolectric.buildActivity(
                ThreatMonitorActivity.class).setup().get();

        StringBuilder text = new StringBuilder();
        collectText(activity.findViewById(android.R.id.content), text);
        assertTrue(text.toString().contains("Auth failure alerts: on"));
        assertTrue(text.toString().contains("suspicious alerts: off"));
        assertTrue(text.toString().contains("minimum severity: high"));
        assertTrue(text.toString().contains("max alerts/hour: 7"));
        assertTrue(text.toString().contains("Security events (7 days): 1"));
        assertTrue(!text.toString().contains("ks1:") && !text.toString().contains("ks2:"));
        assertTrue(!text.toString().contains("password="));
        assertNotNull(activity.findViewById(R.id.threat_open_events));
    }

    private static void collectText(View view, StringBuilder out) {
        if (view instanceof TextView) out.append(((TextView) view).getText()).append('\n');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), out);
        }
    }
}
