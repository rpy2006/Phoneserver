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

/** Phase 1: safe foreground-service dispatch, bounded retries and failure throttling. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ForegroundStartHelperTest {

    private Context context;
    private ShadowAlarmManager alarms;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Shadows.shadowOf((Application) context).clearStartedServices();
        alarms = Shadows.shadowOf((AlarmManager) context.getSystemService(Context.ALARM_SERVICE));
        ForegroundStartHelper.cancelDeferredStart(context);
        ForegroundServiceStateStore.reset();
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        state.consecutiveStartFailures = 0;
        state.lastStartErrorMillis = 0;
        state.lastStartError = "";
        state.lastStartAttemptMillis = 0;
        ForegroundServiceStateStore.get(context).save(state);
        ContentStore.setServerDesiredRunning(context, false);
    }

    @Test
    public void startDispatchesForegroundServiceIntentAndRecordsAttempt() {
        ForegroundStartHelper.StartResult result =
                ForegroundStartHelper.startServer(context, true);
        assertTrue(result.accepted);
        assertFalse(result.blockedBySystem);

        Intent started = Shadows.shadowOf((Application) context).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.class.getName(), started.getComponent().getClassName());
        assertEquals(ServerService.ACTION_START, started.getAction());
        assertTrue(started.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, false));
        assertTrue(ForegroundServiceStateStore.get(context).get().lastStartAttemptMillis > 0);
    }

    @Test
    public void stopDispatchesStopIntentAndCancelsDeferredAttempts() {
        ContentStore.setServerDesiredRunning(context, true);
        ForegroundStartHelper.scheduleDeferredStart(context, 1);
        assertNotNull(alarms.peekNextScheduledAlarm());

        ForegroundStartHelper.StartResult result = ForegroundStartHelper.stopServer(context);
        assertTrue(result.accepted);
        assertEquals(ServerService.ACTION_STOP,
                Shadows.shadowOf((Application) context).getNextStartedService().getAction());
        assertNull(alarms.peekNextScheduledAlarm());
    }

    @Test
    public void deferredRetryBackoffIsBounded() {
        assertEquals(ForegroundStartHelper.FIRST_DEFERRED_DELAY_MS,
                ForegroundStartHelper.delayForAttempt(1));
        assertEquals(ForegroundStartHelper.FIRST_DEFERRED_DELAY_MS * 2,
                ForegroundStartHelper.delayForAttempt(2));
        assertEquals(80_000L, ForegroundStartHelper.delayForAttempt(4));
        assertEquals(ForegroundStartHelper.MAX_DEFERRED_DELAY_MS,
                ForegroundStartHelper.delayForAttempt(ForegroundStartHelper.MAX_DEFERRED_ATTEMPTS));
        assertEquals(ForegroundStartHelper.MAX_DEFERRED_DELAY_MS,
                ForegroundStartHelper.delayForAttempt(ForegroundStartHelper.MAX_DEFERRED_ATTEMPTS + 3));
        assertEquals(ForegroundStartHelper.FIRST_DEFERRED_DELAY_MS,
                ForegroundStartHelper.delayForAttempt(0));
    }

    @Test
    public void deferredStartOnlyScheduledWhenServerIsDesiredRunning() {
        ContentStore.setServerDesiredRunning(context, false);
        ForegroundStartHelper.scheduleDeferredStart(context, 1);
        assertNull(alarms.peekNextScheduledAlarm());

        ContentStore.setServerDesiredRunning(context, true);
        ForegroundStartHelper.scheduleDeferredStart(context, 2);
        ShadowAlarmManager.ScheduledAlarm alarm = alarms.peekNextScheduledAlarm();
        assertNotNull(alarm);
        Intent intent = Shadows.shadowOf(alarm.operation).getSavedIntent();
        assertEquals(DeferredServerStartReceiver.ACTION_DEFERRED_START, intent.getAction());
        assertEquals(2, intent.getIntExtra(ForegroundStartHelper.EXTRA_ATTEMPT, 0));
        assertTrue(alarm.getTriggerAtMs() > System.currentTimeMillis());

        ForegroundStartHelper.cancelDeferredStart(context);
        assertNull(alarms.peekNextScheduledAlarm());
    }

    @Test
    public void consecutiveFailuresThrottleAutomaticStartsButNotManualOnes() {
        ForegroundServiceStateStore store = ForegroundServiceStateStore.get(context);
        ForegroundServiceState state = store.get();
        state.consecutiveStartFailures = ForegroundStartHelper.MAX_CONSECUTIVE_START_FAILURES;
        state.lastStartErrorMillis = System.currentTimeMillis();
        store.save(state);
        assertTrue(ForegroundStartHelper.shouldThrottleAutomaticStart(context));

        // Manual actions pass the userInitiated flag and bypass automatic throttling in ServerService.
        assertTrue(ForegroundStartHelper.startServer(context, true).accepted);
        assertEquals(ServerService.ACTION_START,
                Shadows.shadowOf((Application) context).getNextStartedService().getAction());

        state.lastStartErrorMillis = System.currentTimeMillis()
                - ForegroundStartHelper.START_FAILURE_COOLDOWN_MS - 1;
        store.save(state);
        assertFalse(ForegroundStartHelper.shouldThrottleAutomaticStart(context));
    }

    @Test
    public void bootAttemptsRecordBlockedCountAndSanitizeErrors() {
        ForegroundStartHelper.recordBootAttempt(context,
                ForegroundStartHelper.StartResult.blocked("Android refused password=topSecret"));
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        assertTrue(state.lastBootAttemptMillis > 0);
        assertEquals(1, state.bootBlockedCount);
        assertFalse(state.lastStartError.contains("topSecret"));
        assertTrue(state.lastStartError.contains("[redacted]"));
    }
}
