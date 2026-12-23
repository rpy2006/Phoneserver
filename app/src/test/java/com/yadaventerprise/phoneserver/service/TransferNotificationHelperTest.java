package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowNotificationManager;

/** Phase 2: transfer notifications show real status/actions and honor preferences. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TransferNotificationHelperTest {

    private Context context;
    private ShadowNotificationManager notifications;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        AutomationSettingsStore.reset();
        AutomationSettings defaults = new AutomationSettings();
        AutomationSettingsStore.get(context).save(defaults);
        notifications = Shadows.shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE));
    }

    @Test
    public void runningTransferHasProgressAndPauseCancelActions() {
        TransferRecord r = new TransferRecord();
        r.id = "dl-1";
        r.type = TransferRecord.TYPE_DOWNLOAD;
        r.name = "photo.zip";
        r.status = TransferRecord.STATUS_RUNNING;
        r.totalBytes = 100;
        r.transferredBytes = 40;

        Notification n = TransferNotificationHelper.build(context, r);
        assertEquals("Download: photo.zip", n.extras.getString(Notification.EXTRA_TITLE));
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("40%"));
        assertNotNull(n.actions);
        assertEquals(3, n.actions.length);
        assertEquals("Pause", n.actions[0].title);
        assertEquals("Cancel", n.actions[1].title);
        assertEquals("Open", n.actions[2].title);
    }

    @Test
    public void errorAndNameAreSanitized() {
        TransferRecord r = new TransferRecord();
        r.name = "archive.zip?pw=secretPass";
        r.status = TransferRecord.STATUS_FAILED;
        r.error = "Request failed with Authorization: Bearer token123";

        String text = TransferNotificationHelper.statusText(r);
        assertFalse(text.contains("secretPass"));
        assertFalse(text.contains("token123"));
        assertTrue(text.contains("[redacted]"));
        String title = TransferNotificationHelper.build(context, r).extras.getString(Notification.EXTRA_TITLE);
        assertFalse(title.contains("secretPass"));
    }

    @Test
    public void disabledNotificationsDoNotPost() {
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        s.notifyTransfers = false;
        AutomationSettingsStore.get(context).save(s);
        TransferRecord r = new TransferRecord();
        r.id = "dl-off";
        r.status = TransferRecord.STATUS_COMPLETED;
        r.name = "done.txt";

        TransferNotificationHelper.notify(context, r);
        assertFalse(notifications.getAllNotifications().stream()
                .anyMatch(n -> "Upload: done.txt".equals(n.extras.getString(Notification.EXTRA_TITLE))
                        || "Download: done.txt".equals(n.extras.getString(Notification.EXTRA_TITLE))));
    }

    @Test
    public void enabledNotificationsPost() {
        TransferRecord r = new TransferRecord();
        r.id = "dl-on";
        r.name = "done.txt";
        r.status = TransferRecord.STATUS_COMPLETED;

        TransferNotificationHelper.notify(context, r);
        assertTrue(notifications.getAllNotifications().stream()
                .anyMatch(n -> "Download: done.txt".equals(n.extras.getString(Notification.EXTRA_TITLE))));
    }
}
