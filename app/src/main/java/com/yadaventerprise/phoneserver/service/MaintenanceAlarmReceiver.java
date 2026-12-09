package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceRunner;

public class MaintenanceAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !MaintenanceScheduler.ACTION_RUN.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        final String taskId = intent.getStringExtra(MaintenanceScheduler.EXTRA_TASK_ID);
        final boolean manual = intent.getBooleanExtra(MaintenanceScheduler.EXTRA_MANUAL, false);
        new Thread(() -> {
            try {
                if (manual && taskId != null) {
                    MaintenanceRunner.runNow(app, taskId);
                } else {
                    MaintenanceRunner.runDue(app, taskId);
                }
                MaintenanceScheduler.scheduleNext(app);
            } finally {
                pending.finish();
            }
        }, "PhoneServer-Maintenance").start();
    }
}
