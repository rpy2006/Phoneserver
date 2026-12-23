package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowAlarmManager;

/** Phase 1: boot startup respects the user preference and handles blocked starts safely. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BootReceiverPhase1Test {

    private Context context;
    private ShadowAlarmManager alarms;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Shadows.shadowOf((Application) context).clearStartedServices();
        alarms = Shadows.shadowOf((AlarmManager) context.getSystemService(Context.ALARM_SERVICE));
        ForegroundStartHelper.cancelDeferredStart(context);
        ForegroundServiceStateStore.reset();
        ContentStore.setStartOnBoot(context, false);
        ContentStore.setServerDesiredRunning(context, false);
    }

    @Test
    public void bootWithPreferenceOffDoesNotStartServerAndCancelsDeferredRetry() {
        ContentStore.setServerDesiredRunning(context, true);
        ForegroundStartHelper.scheduleDeferredStart(context, 1);
        assertNotNull(alarms.peekNextScheduledAlarm());

        dispatchBoot();

        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());
        assertFalse(ContentStore.getServerDesiredRunning(context));
        assertNull(alarms.peekNextScheduledAlarm());
    }

    @Test
    public void bootWithPreferenceOnStartsForegroundServiceAndRecordsAttempt() {
        ContentStore.setStartOnBoot(context, true);

        dispatchBoot();

        Intent started = Shadows.shadowOf((Application) context).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.ACTION_START, started.getAction());
        assertFalse(started.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, true));
        assertTrue(ContentStore.getServerDesiredRunning(context));
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        assertTrue(state.lastBootAttemptMillis > 0);
        assertEquals(0, state.bootBlockedCount);
    }

    @Test
    public void unrelatedBroadcastIsIgnored() {
        ContentStore.setStartOnBoot(context, true);
        Intent intent = new Intent(context, BootReceiver.class);
        intent.setAction(Intent.ACTION_POWER_CONNECTED);
        new BootReceiver().onReceive(context, intent);
        assertNull(Shadows.shadowOf((Application) context).getNextStartedService());
        assertEquals(0, ForegroundServiceStateStore.get(context).get().lastBootAttemptMillis);
    }

    private void dispatchBoot() {
        Intent intent = new Intent(context, BootReceiver.class);
        intent.setAction(Intent.ACTION_BOOT_COMPLETED);
        new BootReceiver().onReceive(context, intent);
    }
}
