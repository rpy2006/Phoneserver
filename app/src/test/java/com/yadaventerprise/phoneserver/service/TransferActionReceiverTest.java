package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.data.transfer.TransferStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 2: notification actions dispatch to the existing TransferManager safely. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TransferActionReceiverTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        TransferStore store = TransferStore.get(context);
        com.yadaventerprise.phoneserver.data.transfer.TransferManager.get(context);
        for (TransferRecord existing : store.list()) store.remove(existing.id);
    }

    @Test
    public void pauseActionMarksTransferPaused() {
        TransferRecord r = new TransferRecord();
        r.id = "dl-pause";
        r.type = TransferRecord.TYPE_DOWNLOAD;
        r.name = "a.bin";
        r.status = TransferRecord.STATUS_QUEUED;
        TransferStore.get(context).upsert(r);

        Intent intent = new Intent(context, TransferActionReceiver.class);
        intent.setAction(TransferNotificationHelper.ACTION_PAUSE);
        intent.putExtra(TransferNotificationHelper.EXTRA_TRANSFER_ID, r.id);
        new TransferActionReceiver().onReceive(context, intent);

        TransferRecord updated = TransferStore.get(context).get(r.id);
        assertNotNull(updated);
        assertEquals(TransferRecord.STATUS_PAUSED, updated.status);
    }

    @Test
    public void missingTransferIdIsIgnored() {
        Intent intent = new Intent(context, TransferActionReceiver.class);
        intent.setAction(TransferNotificationHelper.ACTION_CANCEL);
        new TransferActionReceiver().onReceive(context, intent);
        assertEquals(0, TransferStore.get(context).list().size());
    }
}
