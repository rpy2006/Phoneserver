package com.yadaventerprise.phoneserver.data.modules.photo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PhotoBackupStoreTest {

    @Before
    public void setUp() {
        PhotoBackupStore.reset();
    }

    @Test
    public void configClampsAndSanitizes() throws Exception {
        PhotoBackupStore.PhotoBackupConfig config = PhotoBackupStore.PhotoBackupConfig.fromJson(
                new JSONObject()
                        .put("enabled", true)
                        .put("projectId", "p-1")
                        .put("folderPath", "<unsafe>")
                        .put("maxItemsPerRun", 99999)
                        .put("lastStatus", "error: api_key=SECRET"));
        assertTrue(config.enabled);
        assertEquals("p-1", config.projectId);
        assertEquals(PhotoBackupStore.MAX_ITEMS_PER_RUN, config.maxItemsPerRun);
        assertFalse(config.lastStatus.contains("SECRET"));
        PhotoBackupStore.PhotoBackupConfig copy = PhotoBackupStore.PhotoBackupConfig.copy(config);
        assertEquals(config.maxItemsPerRun, copy.maxItemsPerRun);
        assertEquals(config.folderPath, copy.folderPath);
    }

    @Test
    public void indexUpsertsReplacesAndFindsByChecksum() throws Exception {
        PhotoBackupStore store = PhotoBackupStore.get(RuntimeEnvironment.getApplication());
        store.clearIndex();
        PhotoBackupStore.BackupEntry entry = new PhotoBackupStore.BackupEntry();
        entry.mediaId = "images:42";
        entry.fileId = "file-1";
        entry.name = "IMG_0001.jpg";
        entry.checksum = "abc123";
        entry.sizeBytes = 4096;
        entry.dateModified = 100;
        store.upsertEntry(entry);

        Map<String, PhotoBackupStore.BackupEntry> index = store.index();
        assertEquals(1, index.size());
        assertNotNull(store.findByChecksum("ABC123"));
        assertNull(store.findByChecksum("missing"));
        List<PhotoBackupStore.BackupEntry> entries = store.entries();
        assertEquals("file-1", entries.get(0).fileId);

        PhotoBackupStore.BackupEntry replaced = PhotoBackupStore.BackupEntry.fromJson(
                new JSONObject(entry.toJson().toString()));
        replaced.fileId = "file-2";
        store.upsertEntry(replaced);
        assertEquals(1, store.index().size());
        assertEquals("file-2", store.index().get("images:42").fileId);
        assertNull(PhotoBackupStore.BackupEntry.fromJson(new JSONObject()));
    }
}
