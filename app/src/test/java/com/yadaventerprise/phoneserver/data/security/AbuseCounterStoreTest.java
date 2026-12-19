package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import java.io.File;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Abuse streaks must survive a process restart and remain bounded. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AbuseCounterStoreTest {

    private static final long WINDOW = 10L * 60L * 1000L;

    private File tempFile() throws Exception {
        File file = Files.createTempFile("abuse", ".json").toFile();
        assertTrue(file.delete());
        return file;
    }

    @Test
    public void countsPersistAcrossRestart() throws Exception {
        File file = tempFile();
        AbuseCounterStore first = new AbuseCounterStore(file);
        assertEquals(1, first.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW));
        assertEquals(2, first.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW));

        AbuseCounterStore restarted = new AbuseCounterStore(file);
        assertEquals(2, restarted.count(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW));
        assertEquals(3, restarted.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW));
        assertTrue(restarted.isLocked(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", 3, WINDOW));
    }

    @Test
    public void categoriesAndIpsAreIsolated() throws Exception {
        File file = tempFile();
        AbuseCounterStore store = new AbuseCounterStore(file);
        store.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW);
        store.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.6", WINDOW);
        store.record(AbuseCounterStore.CATEGORY_REMOTE_LOGIN, "203.0.113.5", WINDOW);

        assertEquals(1, store.count(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.5", WINDOW));
        assertEquals(1, store.count(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.6", WINDOW));
        assertEquals(1, store.count(AbuseCounterStore.CATEGORY_REMOTE_LOGIN, "203.0.113.5", WINDOW));
        assertEquals(0, store.count(AbuseCounterStore.CATEGORY_SUSPICIOUS, "203.0.113.5", WINDOW));
        assertEquals(3, store.activeKeys(WINDOW));
    }

    @Test
    public void clearingRemovesTheStreak() throws Exception {
        File file = tempFile();
        AbuseCounterStore store = new AbuseCounterStore(file);
        store.record(AbuseCounterStore.CATEGORY_REMOTE_LOGIN, "203.0.113.9", WINDOW);
        store.clear(AbuseCounterStore.CATEGORY_REMOTE_LOGIN, "203.0.113.9");
        assertEquals(0, new AbuseCounterStore(file).count(
                AbuseCounterStore.CATEGORY_REMOTE_LOGIN, "203.0.113.9", WINDOW));
    }

    @Test
    public void staleEntriesAreIgnoredOnLoad() throws Exception {
        File file = tempFile();
        JSONArray times = new JSONArray().put(System.currentTimeMillis() - 2 * WINDOW);
        JSONObject entry = new JSONObject();
        entry.put("key", AbuseCounterStore.CATEGORY_AUTH + "|203.0.113.7");
        entry.put("times", times);
        JSONObject root = new JSONObject();
        root.put("counters", new JSONArray().put(entry));
        JsonStorage.writeJsonAtomic(file, root, true);

        AbuseCounterStore store = new AbuseCounterStore(file);
        assertEquals(0, store.count(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.7", WINDOW));
        assertFalse(store.isLocked(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.7", 2, WINDOW));
    }

    @Test
    public void storedFileContainsOnlyKeysAndTimestamps() throws Exception {
        File file = tempFile();
        AbuseCounterStore store = new AbuseCounterStore(file);
        store.record(AbuseCounterStore.CATEGORY_AUTH, "203.0.113.8", WINDOW);
        String json = JsonStorage.readJson(file).toString();
        assertTrue(json.contains("auth|203.0.113.8"));
        assertFalse(json.contains("password"));
        assertFalse(json.contains("token"));
    }
}
