package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;

/**
 * Requests server startup after device boot when the user enabled Start on Boot.
 *
 * Android 12+ and OEM battery restrictions can refuse a background foreground
 * service start. In that case a bounded deferred retry is scheduled and the
 * blocked attempt is recorded for the Startup & Reboot screen; startup is
 * best-effort, never guaranteed.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        try {
            com.yadaventerprise.phoneserver.data.network.ddns.DdnsScheduler.scheduleNext(app);
            BackupScheduler.scheduleNext(app);
            ScheduledTaskScheduler.scheduleNext(app);
            MaintenanceScheduler.scheduleNext(app);
            WatchdogSettingsStore.get(app).get(); // ensure settings file seeded
            if (!ContentStore.getStartOnBoot(app)) {
                ContentStore.setServerDesiredRunning(app, false);
                ServerWatchdog.cancel(app);
                ForegroundStartHelper.cancelDeferredStart(app);
                return;
            }

            ContentStore.setServerDesiredRunning(app, true);
            ServerWatchdog.scheduleNext(app);
            ForegroundStartHelper.StartResult result =
                    ForegroundStartHelper.start(app, ServerService.ACTION_START, false);
            ForegroundStartHelper.recordBootAttempt(app, result);
            if (!result.accepted) {
                Log.w("BootReceiver", "boot startup refused: " + result.error);
                ForegroundStartHelper.scheduleDeferredStart(app, 1);
                SystemNotifier.serverFailure(app, "Boot startup was blocked: " + result.error);
            }
        } catch (Exception e) {
            // A boot receiver must never crash or block the system boot process.
            Log.e("BootReceiver", "boot startup handling failed", e);
            ForegroundServiceStateStore store = ForegroundServiceStateStore.get(app);
            com.yadaventerprise.phoneserver.data.system.ForegroundServiceState state = store.get();
            state.bootBlockedCount++;
            state.lastBootAttemptMillis = System.currentTimeMillis();
            store.save(state);
        }
    }
}
