package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class WatchdogRecoveryReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !WatchdogRecovery.ACTION_RETRY.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        final int attempt = intent.getIntExtra("attempt", 1);
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                WatchdogController.runRecoveryAttempt(app, attempt, false);
            } catch (Exception e) {
                Log.w("WatchdogRecovery", "recovery retry failed", e);
            } finally {
                pending.finish();
            }
        }, "PhoneServer-WatchdogRecovery").start();
    }
}
