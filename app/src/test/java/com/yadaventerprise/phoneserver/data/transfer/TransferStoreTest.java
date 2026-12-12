package com.yadaventerprise.phoneserver.data.transfer;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TransferStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        TransferStore.reset();
    }

    @Test
    public void upsertAndListPersistsState() {
        TransferRecord r = new TransferRecord();
        r.id = "t1"; r.name = "file.zip"; r.type = TransferRecord.TYPE_DOWNLOAD;
        r.status = TransferRecord.STATUS_RUNNING; r.totalBytes = 100; r.transferredBytes = 40; r.updatedAt = 10;
        TransferStore.get(context).upsert(r);

        TransferRecord loaded = TransferStore.get(context).get("t1");
        assertNotNull(loaded);
        assertEquals(40, loaded.transferredBytes);
        assertEquals(TransferRecord.STATUS_RUNNING, loaded.status);
        assertEquals(1, TransferStore.get(context).list().size());
    }
}
