package com.yadaventerprise.phoneserver.service;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceTask;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceTaskStore;
import java.util.Calendar;
import java.util.List;

/** Schedules the next due maintenance task using AlarmManager (no WorkManager dep). */
public final class MaintenanceScheduler {
    public static final String ACTION_RUN = "com.yadaventerprise.phoneserver.MAINTENANCE_RUN";
    public static final String EXTRA_TASK_ID = "task_id";
    public static final String EXTRA_MANUAL = "manual";
    private static final int REQUEST_CODE_BASE = 9200;

    private MaintenanceScheduler() {}

    public static void scheduleNext(Context context) {
        Context app = context.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        // Cancel previous alarms for known slots (simple fixed pool).
        for (int i = 0; i < 32; i++) am.cancel(pendingIntent(app, i, null, false));

        List<MaintenanceTask> tasks = MaintenanceTaskStore.get(app).all();
        long now = System.currentTimeMillis();
        long earliest = Long.MAX_VALUE;
        String earliestId = null;
        for (MaintenanceTask t : tasks) {
            if (t == null || !t.enabled) continue;
            long next = t.nextRunAt;
            if (next <= 0) next = computeNextRunAt(t, now);
            if (next <= 0) continue;
            if (next < earliest) { earliest = next; earliestId = t.id; }
        }
        if (earliestId == null || earliest == Long.MAX_VALUE) return;
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(earliest, now + 1000L),
                pendingIntent(app, 0, earliestId, false));
    }

    public static void scheduleManual(Context context, String taskId) {
        Context app = context.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null || taskId == null) return;
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 500L,
                pendingIntent(app, 1, taskId, true));
    }

    private static PendingIntent pendingIntent(Context context, int slot, String taskId, boolean manual) {
        Intent intent = new Intent(context, MaintenanceAlarmReceiver.class);
        intent.setAction(ACTION_RUN);
        if (taskId != null) intent.putExtra(EXTRA_TASK_ID, taskId);
        intent.putExtra(EXTRA_MANUAL, manual);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_CODE_BASE + slot, intent, flags);
    }

    public static long computeNextRunAt(MaintenanceTask t, long now) {
        if (t == null) return 0;
        if (MaintenanceTask.SCHEDULE_MANUAL.equals(t.scheduleType)) return 0;
        if (MaintenanceTask.SCHEDULE_CUSTOM.equals(t.scheduleType)) {
            return t.customAtMillis > now ? t.customAtMillis : 0;
        }
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, t.hour)));
        cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, t.minute)));
        if (MaintenanceTask.SCHEDULE_DAILY.equals(t.scheduleType)) {
            if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_YEAR, 1);
            return cal.getTimeInMillis();
        }
        if (MaintenanceTask.SCHEDULE_WEEKLY.equals(t.scheduleType)) {
            int target = Math.max(Calendar.SUNDAY, Math.min(Calendar.SATURDAY, t.dayOfWeek));
            int current = cal.get(Calendar.DAY_OF_WEEK);
            int delta = (target - current + 7) % 7;
            if (delta == 0 && cal.getTimeInMillis() <= now) delta = 7;
            cal.add(Calendar.DAY_OF_YEAR, delta);
            return cal.getTimeInMillis();
        }
        if (MaintenanceTask.SCHEDULE_MONTHLY.equals(t.scheduleType)) {
            int day = Math.max(1, Math.min(28, t.dayOfMonth));
            cal.set(Calendar.DAY_OF_MONTH, day);
            if (cal.getTimeInMillis() <= now) {
                cal.add(Calendar.MONTH, 1);
                cal.set(Calendar.DAY_OF_MONTH, day);
            }
            return cal.getTimeInMillis();
        }
        return 0;
    }
}
