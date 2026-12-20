package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowNotificationManager;

/** Security notifications follow the same policy as webhook alerts. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SystemNotifierSecurityTest {

    private static final int ID_SECURITY = 3007;
    private Context context;
    private ShadowNotificationManager notifications;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowApplication shadowApp =
                Shadows.shadowOf((android.app.Application) context);
        shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        notifications = Shadows.shadowOf(manager);
        notifications.setNotificationsEnabled(true);
        SecuritySettingsStore.reset();
        SecuritySettings settings = SecuritySettingsStore.get(context).get();
        settings.authFailureAlerts = true;
        settings.suspiciousActivityAlerts = true;
        settings.alertMinimumSeverity = SecurityEvent.SEVERITY_MEDIUM;
        settings.maxAlertsPerHour = 20;
        SecuritySettingsStore.get(context).save(settings);
    }

    private SecurityEvent event(String type, String severity, boolean alerted) {
        SecurityEvent event = new SecurityEvent();
        event.type = type;
        event.severity = severity;
        event.detail = "remote login rejected (3 failures in 10 min)";
        event.ip = "203.0.113.44";
        event.alerted = alerted;
        event.autoBlocked = true;
        return event;
    }

    @Test
    public void alertedHighSeverityEventShowsExplainableNotification() {
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_AUTH_FAILURE, SecurityEvent.SEVERITY_HIGH, true), null);

        Notification notification = notifications.getNotification(ID_SECURITY);
        assertNotNull(notification);
        String title = notification.extras.getString(Notification.EXTRA_TITLE, "");
        String text = notification.extras.getString(Notification.EXTRA_TEXT, "");
        assertTrue(title.contains("authentication failure"));
        assertTrue(text.contains("3 failures in 10 min"));
        assertTrue(text.contains("203.0.113.44"));
        assertTrue(text.contains("IP auto-blocked"));
    }

    @Test
    public void unalertedEventDoesNotNotify() {
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_AUTH_FAILURE, SecurityEvent.SEVERITY_HIGH, false), null);
        assertNull(notifications.getNotification(ID_SECURITY));
    }

    @Test
    public void disabledCategoryDoesNotNotify() {
        SecuritySettings settings = SecuritySettingsStore.get(context).get();
        settings.authFailureAlerts = false;
        SecuritySettingsStore.get(context).save(settings);
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_AUTH_FAILURE, SecurityEvent.SEVERITY_HIGH, true), settings);
        assertNull(notifications.getNotification(ID_SECURITY));
    }

    @Test
    public void severityBelowMinimumDoesNotNotify() {
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_AUTH_FAILURE, SecurityEvent.SEVERITY_LOW, true), null);
        assertNull(notifications.getNotification(ID_SECURITY));
    }

    @Test
    public void notificationsDisabledGloballyDoNotNotify() {
        notifications.setNotificationsEnabled(false);
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_SUSPICIOUS_PATH, SecurityEvent.SEVERITY_HIGH, true), null);
        assertNull(notifications.getNotification(ID_SECURITY));
    }

    @Test
    public void suspiciousAlertsCanBeToggledIndependently() {
        SecuritySettings settings = SecuritySettingsStore.get(context).get();
        settings.suspiciousActivityAlerts = false;
        SecuritySettingsStore.get(context).save(settings);
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_SUSPICIOUS_PATH, SecurityEvent.SEVERITY_HIGH, true), settings);
        assertNull(notifications.getNotification(ID_SECURITY));

        settings.suspiciousActivityAlerts = true;
        SystemNotifier.securityEvent(context,
                event(SecurityEvent.TYPE_SUSPICIOUS_PATH, SecurityEvent.SEVERITY_HIGH, true), settings);
        assertNotNull(notifications.getNotification(ID_SECURITY));
        assertEquals("Security alert: suspicious request",
                notifications.getNotification(ID_SECURITY).extras.getString(Notification.EXTRA_TITLE));
    }
}
