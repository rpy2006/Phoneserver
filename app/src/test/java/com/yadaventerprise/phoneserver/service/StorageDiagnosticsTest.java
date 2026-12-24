package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.StorageDiagnosticsStateStore;
import com.yadaventerprise.phoneserver.data.system.StorageSnapshot;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 3: storage diagnostics read real capacity and sanitize persisted snapshots. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class StorageDiagnosticsTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        StorageDiagnosticsStateStore.reset();
    }

    @Test
    public void snapshotReadsRealCapacityAndFootprint() {
        StorageSnapshot s = StorageDiagnostics.captureAndSave(context);
        assertTrue(s.timestampMillis > 0);
        assertTrue(s.dataRootTotalBytes >= 0);
        assertTrue(s.dataRootFreeBytes >= 0);
        assertTrue(s.phoneServerBytes >= 0);
        assertTrue(s.warningThresholdMb >= 10);
        assertFalse(s.dataRootPath.contains("pw=secret"));

        StorageDiagnosticsStateStore.reset();
        StorageSnapshot loaded = StorageDiagnosticsStateStore.get(context).get();
        assertEquals(s.dataRootTotalBytes, loaded.dataRootTotalBytes);
        assertEquals(s.phoneServerBytes, loaded.phoneServerBytes);
    }

    @Test
    public void boundedFolderSizeCountsRealFiles() throws Exception {
        File dir = new File(context.getFilesDir(), "phase3-storage-test");
        File child = new File(dir, "nested");
        assertTrue(child.mkdirs());
        byte[] payload = new byte[4096];
        try (FileOutputStream out = new FileOutputStream(new File(child, "blob.bin"))) {
            out.write(payload);
        }
        assertEquals(4096L, ResourceMonitor.safeFolderSize(dir, 2, 100));
        assertEquals(0L, ResourceMonitor.safeFolderSize(dir, 0, 100));
    }

    @Test
    public void lowStorageWarningUsesConfiguredThreshold() {
        StorageSnapshot s = new StorageSnapshot();
        s.warningThresholdMb = 100;
        s.dataRootFreeBytes = 50L * 1024 * 1024;
        assertTrue(StorageDiagnostics.isLowStorage(s));
        s.dataRootFreeBytes = 200L * 1024 * 1024;
        assertFalse(StorageDiagnostics.isLowStorage(s));
        s.dataRootFreeBytes = -1;
        assertFalse(StorageDiagnostics.isLowStorage(s));
        assertEquals("Unavailable", StorageDiagnostics.formatBytes(-1));
        assertEquals("Unavailable", StorageDiagnostics.formatPercent(-1));
    }

    @Test
    public void snapshotPersistsSanitizedPath() {
        StorageSnapshot s = StorageDiagnostics.snapshot(context);
        s.dataRootPath = "/storage/emulated/0/pw=secretToken " + new String(new char[200]).replace('\0', 'x');
        StorageDiagnosticsStateStore.get(context).save(s);
        StorageDiagnosticsStateStore.reset();
        StorageSnapshot loaded = StorageDiagnosticsStateStore.get(context).get();
        assertFalse(loaded.dataRootPath.contains("secretToken"));
        assertTrue(loaded.dataRootPath.length() <= 162);
    }
}
