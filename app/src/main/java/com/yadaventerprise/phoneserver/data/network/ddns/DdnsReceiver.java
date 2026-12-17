package com.yadaventerprise.phoneserver.data.network.ddns;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarm callback for the DDNS updater; all work happens off the main thread. */
public class DdnsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !DdnsScheduler.ACTION_RUN.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                DdnsUpdater.runOnce(app, false);
            } finally {
                DdnsScheduler.scheduleNext(app);
                pending.finish();
            }
        }, "PhoneServer-Ddns").start();
    }
}
