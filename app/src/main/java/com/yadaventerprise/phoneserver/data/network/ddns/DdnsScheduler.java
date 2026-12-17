package com.yadaventerprise.phoneserver.data.network.ddns;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Periodically runs the DDNS updater while dynamic DNS is enabled. */
public final class DdnsScheduler {

    public static final String ACTION_RUN = "com.yadaventerprise.phoneserver.DDNS_RUN";
    private static final int REQUEST_CODE = 9601;

    private DdnsScheduler() {
    }

    public static synchronized void scheduleNext(Context context) {
        Context app = context.getApplicationContext();
        AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        PendingIntent pending = pending(app);
        DdnsConfig config = DdnsStore.get(app).get();
        if (!config.enabled) {
            manager.cancel(pending);
            return;
        }
        long interval = DdnsConfig.clampInterval(config.intervalMinutes) * 60_000L;
        long first = System.currentTimeMillis() + interval;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.setInexactRepeating(AlarmManager.RTC_WAKEUP, first, interval, pending);
        } else {
            manager.setRepeating(AlarmManager.RTC_WAKEUP, first, interval, pending);
        }
    }

    public static void cancel(Context context) {
        AlarmManager manager = (AlarmManager) context.getApplicationContext()
                .getSystemService(Context.ALARM_SERVICE);
        if (manager != null) manager.cancel(pending(context.getApplicationContext()));
    }

    private static PendingIntent pending(Context app) {
        Intent intent = new Intent(app, DdnsReceiver.class);
        intent.setAction(ACTION_RUN);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(app, REQUEST_CODE, intent, flags);
    }
}
