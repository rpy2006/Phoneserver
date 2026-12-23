package com.yadaventerprise.phoneserver.data.modules.clipboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import java.util.List;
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
public class ClipboardModuleTest {

    @Before
    public void setUp() throws Exception {
        ModuleSecretBox.reset();
        ClipboardStore.reset();
        ClipboardStore store = ClipboardStore.get(RuntimeEnvironment.getApplication());
        ClipboardConfig config = new ClipboardConfig();
        config.enabled = true;
        config.allowRead = true;
        config.allowWrite = true;
        config.historySize = ClipboardConfig.MIN_HISTORY;
        config.ttlSeconds = 60;
        store.saveConfig(config);
        store.clear();
    }

    @Test
    public void postStoresEncryptedContentAndSummaryHasNoPlaintext() throws Exception {
        ClipboardEntry entry = ClipboardSyncService.post(RuntimeEnvironment.getApplication(),
                "hello clipboard", ClipboardPolicy.SOURCE_API, 1000L);
        ClipboardStore store = ClipboardStore.get(RuntimeEnvironment.getApplication());
        ClipboardEntry loaded = store.find(entry.id, 1000L);
        assertNotNull(loaded);
        assertEquals("hello clipboard", loaded.plainContent());
        assertTrue(ModuleSecretBox.isEncrypted(loaded.encryptedContent));
        assertFalse(loaded.toStoredJson().toString().contains("hello clipboard"));
        assertFalse(loaded.toSummaryJson().toString().contains("hello clipboard"));
        assertEquals("hello clipboard".length(), loaded.toSummaryJson().optInt("length"));
    }

    @Test
    public void historyIsBoundedAndExpiredEntriesArePruned() throws Exception {
        ClipboardStore store = ClipboardStore.get(RuntimeEnvironment.getApplication());
        for (int i = 0; i < ClipboardConfig.MIN_HISTORY + 3; i++) {
            ClipboardSyncService.post(RuntimeEnvironment.getApplication(),
                    "entry-" + i, ClipboardPolicy.SOURCE_API, 1000L + i);
        }
        List<ClipboardEntry> entries = store.entries(1000L + ClipboardConfig.MIN_HISTORY + 10);
        assertEquals(ClipboardConfig.MIN_HISTORY, entries.size());
        assertNull(store.find(entries.get(0).id, 1000L + 120_000L));
    }

    @Test
    public void disabledSyncRejectsWrites() throws Exception {
        ClipboardStore store = ClipboardStore.get(RuntimeEnvironment.getApplication());
        ClipboardConfig config = store.getConfig();
        config.enabled = false;
        store.saveConfig(config);
        try {
            ClipboardSyncService.post(RuntimeEnvironment.getApplication(), "x", ClipboardPolicy.SOURCE_API, 1000L);
            org.junit.Assert.fail("expected rejection");
        } catch (IllegalStateException expected) {
        }
    }
}
