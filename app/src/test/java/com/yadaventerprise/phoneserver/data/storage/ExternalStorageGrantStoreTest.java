package com.yadaventerprise.phoneserver.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ExternalStorageGrantStoreTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void putReplacesAndRemoveForgetsOneVolume() {
        ExternalStorageGrantStore store = newStore();
        assertTrue(store.put("sd-1234ABCD", "SD card", "content://com.android.externalstorage.documents/tree/1234ABCD%3A"));
        assertTrue(store.put("sd-1234ABCD", "Renamed card", "content://com.android.externalstorage.documents/tree/1234ABCD%3A2"));

        List<ExternalStorageGrant> all = store.all();
        assertEquals(1, all.size());
        assertEquals("Renamed card", all.get(0).label);
        assertNotNull(store.get("sd-1234ABCD"));

        store.remove("sd-1234ABCD");
        assertTrue(store.all().isEmpty());
        assertNull(store.get("sd-1234ABCD"));
    }

    @Test
    public void malformedGrantsAreRejected() {
        ExternalStorageGrantStore store = newStore();
        assertFalse(store.put("../escape", "Bad", "content://example/tree/root"));
        assertFalse(store.put("sd-ok", "Bad", "file:///sdcard"));
        assertTrue(store.all().isEmpty());
    }

    @Test
    public void corruptMetadataIsTreatedAsEmpty() throws Exception {
        File meta = folder.newFile("external-storage-grants.json");
        java.io.FileOutputStream out = new java.io.FileOutputStream(meta);
        out.write("{not json".getBytes("UTF-8"));
        out.close();

        ExternalStorageGrantStore store = new ExternalStorageGrantStore(meta);
        assertTrue(store.all().isEmpty());
        assertTrue(store.put("sd-abc", "USB drive", "content://example/tree/usb"));
        assertEquals(1, store.all().size());
    }

    private ExternalStorageGrantStore newStore() {
        try {
            return new ExternalStorageGrantStore(folder.newFile("grants-" + System.nanoTime() + ".json"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
