package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;

/** Best-effort bounded retry after Android refuses an automatic foreground-service start. */
public class DeferredServerStartReceiver extends BroadcastReceiver {

    public static final String ACTION_DEFERRED_START =
            "com.yadaventerprise.phoneserver.DEFERRED_SERVER_START";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_DEFERRED_START.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        int attempt = intent.getIntExtra(ForegroundStartHelper.EXTRA_ATTEMPT, 1);
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                if (!ContentStore.getServerDesiredRunning(app)) {
                    ForegroundStartHelper.cancelDeferredStart(app);
                    return;
                }
                ForegroundStartHelper.StartResult result =
                        ForegroundStartHelper.start(app, ServerService.ACTION_START, false);
                if (!result.accepted) {
                    Log.w("DeferredServerStart", "attempt " + attempt + " refused: " + result.error);
                    if (attempt < ForegroundStartHelper.MAX_DEFERRED_ATTEMPTS) {
                        ForegroundStartHelper.scheduleDeferredStart(app, attempt + 1);
                    }
                } else {
                    ForegroundStartHelper.cancelDeferredStart(app);
                }
            } catch (Exception e) {
                Log.w("DeferredServerStart", "deferred start failed", e);
            } finally {
                pending.finish();
            }
        }, "PhoneServer-DeferredStart").start();
    }
}
