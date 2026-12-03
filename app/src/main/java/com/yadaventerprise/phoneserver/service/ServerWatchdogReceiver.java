package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class ServerWatchdogReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ServerWatchdog.ACTION_CHECK.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                WatchdogController.runCheck(app);
            } catch (Exception e) {
                Log.w("ServerWatchdog", "watchdog check failed", e);
            } finally {
                try {
                    ServerWatchdog.scheduleNext(app);
                } finally {
                    pending.finish();
                }
            }
        }, "PhoneServer-Watchdog").start();
    }
}
