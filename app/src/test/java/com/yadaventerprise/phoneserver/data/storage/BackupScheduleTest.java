package com.yadaventerprise.phoneserver.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BackupScheduleTest {

    @Test
    public void firstRunSchedulesAfterOneInterval() {
        long now = 1_000_000L;
        long next = BackupSchedule.computeNextRun(0, 24, now);
        assertEquals(now + 24L * 60L * 60L * 1000L, next);
    }

    @Test
    public void nextRunUsesLastRunPlusInterval() {
        long now = 1_000_000L;
        long lastRun = now - 60_000L;
        long next = BackupSchedule.computeNextRun(lastRun, 6, now);
        assertEquals(lastRun + 6L * 60L * 60L * 1000L, next);
    }

    @Test
    public void overdueRunIsScheduledSoonInsteadOfInThePast() {
        long now = 10_000_000L;
        long next = BackupSchedule.computeNextRun(1L, 1, now);
        assertTrue(next > now);
        assertEquals(now + 60_000L, next);
    }

    @Test
    public void intervalIsClampedToSafeRange() {
        long now = 1_000_000L;
        assertEquals(now + 60L * 60L * 1000L,
                BackupSchedule.computeNextRun(0, 0, now));
        assertEquals(now + 168L * 60L * 60L * 1000L,
                BackupSchedule.computeNextRun(0, 999, now));
    }

    @Test
    public void fromJsonClampsInvalidConfigurationAndPreservesStatus() throws Exception {
        org.json.JSONObject json = new org.json.JSONObject();
        json.put("enabled", true);
        json.put("intervalHours", -5);
        json.put("retainPerProject", 9999);
        json.put("includeFiles", true);
        json.put("lastRunAt", 1234L);
        json.put("nextRunAt", 5678L);
        json.put("lastSuccessCount", 2);
        json.put("lastFailureCount", 1);
        json.put("lastResult", "partial");
        json.put("lastError", "one project failed");

        BackupSchedule schedule = BackupSchedule.fromJson(json);

        assertTrue(schedule.enabled);
        assertEquals(1, schedule.intervalHours);
        assertEquals(BackupManager.MAX_BACKUPS_PER_PROJECT, schedule.retainPerProject);
        assertEquals(1234L, schedule.lastRunAt);
        assertEquals(5678L, schedule.nextRunAt);
        assertEquals(2, schedule.lastSuccessCount);
        assertEquals(1, schedule.lastFailureCount);
        assertEquals("partial", schedule.lastResult);
        assertEquals("one project failed", schedule.lastError);
    }

    @Test
    public void fromJsonFallsBackToDefaultsForMalformedTypes() throws Exception {
        org.json.JSONObject json = new org.json.JSONObject();
        json.put("intervalHours", "not-a-number");
        json.put("retainPerProject", "bad");
        json.put("enabled", "not-a-boolean");

        BackupSchedule schedule = BackupSchedule.fromJson(json);

        assertEquals(24, schedule.intervalHours);
        assertEquals(10, schedule.retainPerProject);
        org.junit.Assert.assertFalse(schedule.enabled);
    }

    @Test
    public void lastRunNearOverflowSchedulesInTheFuture() {
        long now = 1_000_000L;
        long next = BackupSchedule.computeNextRun(Long.MAX_VALUE - 10, 24, now);
        assertTrue(next > now);
        assertEquals(now + 60_000L, next);
    }
}
