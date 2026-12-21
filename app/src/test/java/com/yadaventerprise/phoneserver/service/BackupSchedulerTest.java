package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.BackupSchedule;
import com.yadaventerprise.phoneserver.data.storage.BackupScheduleStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Scheduled backup status/concurrency regression tests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BackupSchedulerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        BackupScheduleStore.reset();
        File scheduleFile = SecurityPaths.backupSchedule(context);
        if (scheduleFile.exists()) assertTrue(scheduleFile.delete());
    }

    @Test
    public void runNowRecordsStatusAndClampsConfiguration() throws Exception {
        BackupSchedule schedule = new BackupSchedule();
        schedule.enabled = true;
        schedule.intervalHours = -3;
        schedule.retainPerProject = 9999;
        BackupScheduleStore.get(context).save(schedule);

        BackupScheduler.RunResult result = BackupScheduler.runNow(context);

        assertEquals(0, result.failureCount);
        assertEquals(0, result.projectCount);
        BackupSchedule after = BackupScheduleStore.get(context).get();
        assertTrue(after.lastRunAt > 0);
        assertTrue(after.nextRunAt > 0);
        assertEquals("no-projects", after.lastResult);
        assertEquals(1, after.intervalHours);
        assertEquals(BackupSchedule.fromJson(new org.json.JSONObject()).retainPerProject,
                after.retainPerProject);
    }

    @Test
    public void overlappingRunDoesNotMutateLastRunStatus() throws Exception {
        BackupSchedule schedule = new BackupSchedule();
        schedule.enabled = true;
        BackupScheduleStore.get(context).save(schedule);
        BackupScheduler.runNow(context);
        BackupSchedule before = BackupScheduleStore.get(context).get();
        assertTrue(before.lastRunAt > 0);

        Field field = BackupScheduler.class.getDeclaredField("RUNNING");
        field.setAccessible(true);
        AtomicBoolean running = (AtomicBoolean) field.get(null);
        assertTrue(running.compareAndSet(false, true));
        try {
            BackupScheduler.RunResult overlap = BackupScheduler.runNow(context);
            assertEquals(1, overlap.failureCount);
            assertTrue(overlap.errors.get(0).contains("already running"));

            BackupSchedule after = BackupScheduleStore.get(context).get();
            assertEquals(before.lastRunAt, after.lastRunAt);
            assertEquals(before.nextRunAt, after.nextRunAt);
            assertEquals(before.lastResult, after.lastResult);
            assertEquals(before.lastError, after.lastError);
        } finally {
            running.set(false);
        }

        // A normal pass after the guard is released still records its status.
        BackupScheduler.runNow(context);
        BackupSchedule after = BackupScheduleStore.get(context).get();
        assertTrue(after.lastRunAt >= before.lastRunAt);
        assertFalse("no errors expected", after.lastError.contains("already running"));
    }
}
