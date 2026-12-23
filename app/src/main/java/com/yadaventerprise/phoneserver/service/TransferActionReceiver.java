package com.yadaventerprise.phoneserver.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.transfer.TransferManager;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.data.transfer.TransferStore;

/** Handles Pause/Resume/Cancel/Retry actions from transfer notifications. */
public class TransferActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        String id = intent.getStringExtra(TransferNotificationHelper.EXTRA_TRANSFER_ID);
        if (id == null || id.trim().isEmpty()) return;
        Context app = context.getApplicationContext();
        TransferManager tm = TransferManager.get(app);
        TransferRecord r = TransferStore.get(app).get(id);
        String action = intent.getAction();
        if (TransferNotificationHelper.ACTION_PAUSE.equals(action)) {
            tm.pause(id);
            if (r != null) {
                r.status = TransferRecord.STATUS_PAUSED;
                r.error = "Paused";
                tm.update(r);
                TransferNotificationHelper.notify(app, r);
            }
        } else if (TransferNotificationHelper.ACTION_RESUME.equals(action)) {
            tm.resume(id);
            if (r != null) { r.status = TransferRecord.STATUS_QUEUED; tm.update(r); TransferNotificationHelper.notify(app, r); }
        } else if (TransferNotificationHelper.ACTION_CANCEL.equals(action)) {
            tm.cancel(id);
            TransferRecord updated = TransferStore.get(app).get(id);
            if (updated != null) {
                if (!TransferRecord.STATUS_CANCELED.equals(updated.status)) {
                    updated.status = TransferRecord.STATUS_CANCELED;
                    updated.error = "Canceled";
                    tm.update(updated);
                }
                TransferNotificationHelper.notify(app, updated);
            } else {
                TransferNotificationHelper.cancel(app, id);
            }
        } else if (TransferNotificationHelper.ACTION_RETRY.equals(action)) {
            tm.retry(id);
            if (r != null) { r.status = TransferRecord.STATUS_QUEUED; r.error = ""; tm.update(r); TransferNotificationHelper.notify(app, r); }
        }
    }
}
