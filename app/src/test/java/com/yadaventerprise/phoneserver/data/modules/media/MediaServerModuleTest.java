package com.yadaventerprise.phoneserver.data.modules.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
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
public class MediaServerModuleTest {

    @Before
    public void setUp() throws Exception {
        MediaServerStore.reset();
        MediaServerStore store = MediaServerStore.get(RuntimeEnvironment.getApplication());
        MediaServerConfig config = store.getConfig();
        config.enabled = true;
        config.maxHistory = MediaServerConfig.MIN_HISTORY;
        config.ticketTtlSeconds = 120;
        store.saveConfig(config);
        store.saveIndex(new ArrayList<>());
        store.clearHistory();
        for (MediaPlaylist playlist : store.playlists()) {
            store.deletePlaylist(playlist.id);
        }
    }

    @Test
    public void policyAllowsOnlyInlineSafePlayableMimeTypes() {
        assertTrue(MediaServerPolicy.isPlayableMime("audio/mpeg"));
        assertTrue(MediaServerPolicy.isPlayableMime("video/mp4"));
        assertTrue(MediaServerPolicy.isPlayableMime("image/png"));
        assertFalse(MediaServerPolicy.isPlayableMime("application/x-msdownload"));
        assertFalse(MediaServerPolicy.isPlayableMime("text/html"));
        assertEquals("audio/mpeg", MediaServerPolicy.mimeFor("song.mp3", ""));
        assertEquals("audio/mpeg", MediaServerPolicy.mimeFor("data.bin", "AUDIO/MPEG"));
        assertEquals("", MediaServerPolicy.mimeFor("malware.exe", "application/octet-stream"));
        assertEquals("videos", MediaServerPolicy.categoryFor("video/mp4"));
    }

    @Test
    public void configClampsAndNeverExposesSigningSecret() throws Exception {
        MediaServerConfig config = MediaServerConfig.fromJson(new JSONObject()
                .put("enabled", false)
                .put("maxItems", 99999)
                .put("maxPlaylists", 0)
                .put("maxHistory", 1)
                .put("ticketTtlSeconds", 5)
                .put("signingSecret", "not-a-secret"));
        assertFalse(config.enabled);
        assertEquals(MediaServerConfig.MAX_ITEMS, config.maxItems);
        assertEquals(MediaServerConfig.MIN_PLAYLISTS, config.maxPlaylists);
        assertEquals(MediaServerConfig.MIN_HISTORY, config.maxHistory);
        assertEquals(MediaServerConfig.MIN_TICKET_SECONDS, config.ticketTtlSeconds);
        assertEquals(64, config.signingSecret.length());
        assertTrue(config.publicJson().optBoolean("signingConfigured"));
        assertFalse(config.publicJson().has("signingSecret"));
        assertEquals(MediaServerConfig.MIN_TICKET_SECONDS, MediaServerConfig.copy(config).ticketTtlSeconds);
    }

    @Test
    public void indexEntryPlaylistAndHistoryRoundTrip() throws Exception {
        MediaServerStore store = MediaServerStore.get(RuntimeEnvironment.getApplication());
        MediaIndexEntry entry = MediaIndexEntry.create("project-1", "file-1", "Track.mp3",
                "audio/mpeg", 4096, "abc123", 1000);
        assertEquals("audio", entry.category);
        assertEquals("/api/v1/modules/media/stream/file-1", entry.streamPath());
        assertNull(MediaIndexEntry.fromJson(null));

        List<MediaIndexEntry> entries = new ArrayList<>();
        entries.add(entry);
        store.saveIndex(entries);
        assertNotNull(store.find("file-1"));

        MediaPlaylist playlist = MediaPlaylist.create("pl-1", 1000, "Road trip");
        assertTrue(playlist.add("file-1"));
        assertFalse(playlist.add("file-1"));
        assertFalse(playlist.add("../bad"));
        assertTrue(store.savePlaylist(playlist, true));
        assertEquals(1, store.getPlaylist("pl-1").fileIds.size());
        assertTrue(MediaPlaylist.copy(playlist).fileIds.contains("file-1"));

        for (int i = 0; i < MediaServerConfig.MIN_HISTORY + 4; i++) {
            store.append(MediaPlayEntry.create(i, entry, 206, true),
                    MediaServerConfig.MIN_HISTORY);
        }
        assertEquals(MediaServerConfig.MIN_HISTORY, store.history(100).size());
        assertTrue(store.history(2).get(0).range);
        store.clearHistory();
        assertTrue(store.history(10).isEmpty());
        store.deletePlaylist("pl-1");
        assertTrue(store.playlists().isEmpty());
    }

    @Test
    public void signedTicketsVerifyOwnershipLifetimeAndTampering() throws Exception {
        MediaServerStore store = MediaServerStore.get(RuntimeEnvironment.getApplication());
        List<MediaIndexEntry> entries = new ArrayList<>();
        entries.add(MediaIndexEntry.create("project-1", "file-1", "Clip.mp4",
                "video/mp4", 8192, "sum", 1000));
        store.saveIndex(entries);

        long now = 1_000_000L;
        JSONObject ticket = MediaServerService.createTicket(
                RuntimeEnvironment.getApplication(), "file-1", now);
        String url = ticket.optString("url", "");
        assertTrue(url.startsWith("/media/stream?file=file-1&exp="));
        String exp = String.valueOf(ticket.optLong("expiresAt"));
        String sig = url.substring(url.indexOf("&sig=") + 5);

        assertNotNull(MediaServerService.verifyTicket(
                RuntimeEnvironment.getApplication(), "file-1", exp, sig, now));
        assertNull(MediaServerService.verifyTicket(
                RuntimeEnvironment.getApplication(), "file-1", exp, sig, now + 121_000L));
        assertNull(MediaServerService.verifyTicket(
                RuntimeEnvironment.getApplication(), "file-1", String.valueOf(now - 10_000L), sig, now));
        assertNull(MediaServerService.verifyTicket(
                RuntimeEnvironment.getApplication(), "file-1", exp, sig + "0", now));
        assertNull(MediaServerService.verifyTicket(
                RuntimeEnvironment.getApplication(), "file-2", exp, sig, now));
        try {
            MediaServerService.createTicket(RuntimeEnvironment.getApplication(), "missing", now);
            org.junit.Assert.fail("unknown file should be rejected");
        } catch (IllegalArgumentException expected) {
        }
    }
}
