package com.yadaventerprise.phoneserver.service;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogRetryPolicy;

public final class WatchdogRecovery {

    public static final String ACTION_RETRY = "com.yadaventerprise.phoneserver.WATCHDOG_RECOVERY_RETRY";
    private static final int REQUEST_CODE = 9202;

    private WatchdogRecovery() {
    }

    public static void scheduleRetry(Context context, int attempt, int maxRetries) {
        if (attempt <= 0 || !WatchdogRetryPolicy.hasAttemptsLeft(attempt, maxRetries)) return;
        Context app = context.getApplicationContext();
        AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;
        long delay = WatchdogRetryPolicy.delayForAttempt(attempt);
        long at = System.currentTimeMillis() + delay;
        PendingIntent intent = pendingIntent(app, attempt + 1);
        try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent);
        } catch (SecurityException e) {
            Log.w("WatchdogRecovery", "could not schedule recovery retry", e);
            alarmManager.set(AlarmManager.RTC_WAKEUP, at, intent);
        }
    }

    public static void cancel(Context context) {
        Context app = context.getApplicationContext();
        AlarmManager alarmManager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;
        for (int attempt = 1; attempt <= 4; attempt++) {
            alarmManager.cancel(pendingIntent(app, attempt));
        }
    }

    private static PendingIntent pendingIntent(Context context, int attempt) {
        Intent intent = new Intent(context, WatchdogRecoveryReceiver.class);
        intent.setAction(ACTION_RETRY);
        intent.putExtra("attempt", attempt);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_CODE + attempt, intent, flags);
    }
}
