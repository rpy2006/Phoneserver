package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.ServiceInfo;
import androidx.core.app.NotificationCompat;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowService;

/** Phase 1: persistent status notification shows real state and exposes Start/Stop/Open. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerForegroundNotificationTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ForegroundServiceStateStore.reset();
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        state.lastStartError = "";
        state.consecutiveStartFailures = 0;
        ForegroundServiceStateStore.get(context).save(state);
    }

    @Test
    public void channelIsLowImportance() {
        ServerForegroundNotification.createChannel(context);
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel = manager.getNotificationChannel(ServerForegroundNotification.CHANNEL_ID);
        assertNotNull(channel);
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.getImportance());
    }

    @Test
    public void runningNotificationHasConnectionInfoAndThreeActions() {
        Notification notification = ServerForegroundNotification.build(
                context, ServerForegroundNotification.Status.RUNNING, "");
        CharSequence title = notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE);
        CharSequence text = notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT);
        assertEquals("PhoneServer is online", title.toString());
        assertTrue(text.toString().contains(":" + ServerService.PORT));
        assertNotNull(notification.contentIntent);
        assertTrue((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        assertNotNull(notification.actions);
        assertEquals(3, notification.actions.length);
        assertEquals("Start", notification.actions[0].title.toString());
        assertEquals("Stop", notification.actions[1].title.toString());
        assertEquals("Open", notification.actions[2].title.toString());
    }

    @Test
    public void failureNotificationRedactsCredentialsAndKeepsStartAction() {
        Notification notification = ServerForegroundNotification.build(
                context, ServerForegroundNotification.Status.FAILED,
                "Bind failed for password=superSecretValue");
        CharSequence title = notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE);
        CharSequence text = notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT);
        assertEquals("PhoneServer needs attention", title.toString());
        assertFalse(text.toString().contains("superSecretValue"));
        assertTrue(text.toString().contains("[redacted]"));
        assertEquals(3, notification.actions.length);
        assertEquals("Start", notification.actions[0].title.toString());
    }

    @Test
    public void startForegroundUsesDeclaredDataSyncTypeAndUpdatesNotification() {
        ServerService service = Robolectric.buildService(ServerService.class).create().get();
        assertTrue(ServerForegroundNotification.startForeground(
                service, ServerForegroundNotification.Status.RUNNING, ""));

        ShadowService shadow = Shadows.shadowOf(service);
        assertEquals(ServerForegroundNotification.NOTIFICATION_ID, shadow.getLastForegroundNotificationId());
        assertNotNull(shadow.getLastForegroundNotification());
        assertEquals("PhoneServer is online",
                shadow.getLastForegroundNotification().extras
                        .getCharSequence(NotificationCompat.EXTRA_TITLE).toString());
        try {
            java.lang.reflect.Method method =
                    ShadowService.class.getDeclaredMethod("getForegroundServiceType");
            method.setAccessible(true);
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, (int) method.invoke(shadow));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not inspect foreground service type", e);
        }

        ServerForegroundNotification.update(service, ServerForegroundNotification.Status.FAILED, "Port busy");
        Notification updated = Shadows.shadowOf((NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE))
                .getNotification(ServerForegroundNotification.NOTIFICATION_ID);
        assertNotNull(updated);
        assertEquals("PhoneServer needs attention",
                updated.extras.getCharSequence(NotificationCompat.EXTRA_TITLE).toString());
        assertTrue(updated.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)
                .toString().contains("Port busy"));

        ServerForegroundNotification.stopForeground(service);
        assertTrue(shadow.isForegroundStopped());
    }

    @Test
    public void startActionCarriesUserInitiatedFlagAndTargetsServerService() {
        Notification notification = ServerForegroundNotification.build(
                context, ServerForegroundNotification.Status.STARTING, "");
        android.content.Intent saved = Shadows.shadowOf(notification.actions[0].actionIntent).getSavedIntent();
        assertEquals(ServerService.ACTION_START, saved.getAction());
        assertTrue(saved.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, false));
        assertEquals(ServerService.class.getName(), saved.getComponent().getClassName());
        assertTrue(Shadows.shadowOf(notification.actions[1].actionIntent).isServiceIntent());
        assertTrue(Shadows.shadowOf(notification.actions[2].actionIntent).isActivityIntent());
    }
}
