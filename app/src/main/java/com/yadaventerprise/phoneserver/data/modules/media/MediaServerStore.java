package com.yadaventerprise.phoneserver.data.modules.media;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private media index, playlists, config and play history. */
public final class MediaServerStore {

    private static volatile MediaServerStore instance;
    private final File configFile;
    private final File indexFile;
    private final File playlistsFile;
    private final File historyFile;
    private final Object configLock = new Object();
    private final Object indexLock = new Object();
    private final Object playlistsLock = new Object();
    private final Object historyLock = new Object();

    private MediaServerStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "media-config.json");
        this.indexFile = new File(dir, "media-index.json");
        this.playlistsFile = new File(dir, "media-playlists.json");
        this.historyFile = new File(dir, "media-history.json");
    }

    public static MediaServerStore get(Context context) {
        if (instance == null) {
            synchronized (MediaServerStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new MediaServerStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public MediaServerConfig getConfig() {
        synchronized (configLock) {
            try {
                return MediaServerConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new MediaServerConfig();
            }
        }
    }

    public void saveConfig(MediaServerConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<MediaIndexEntry> index() {
        synchronized (indexLock) {
            return readIndex();
        }
    }

    public MediaIndexEntry find(String fileId) {
        if (fileId == null) return null;
        synchronized (indexLock) {
            for (MediaIndexEntry entry : readIndex()) {
                if (entry.fileId.equals(fileId)) return entry;
            }
            return null;
        }
    }

    public void saveIndex(List<MediaIndexEntry> entries) throws Exception {
        synchronized (indexLock) {
            JSONArray arr = new JSONArray();
            for (MediaIndexEntry entry : entries) {
                if (entry != null) arr.put(entry.toJson());
            }
            JsonStorage.writeJsonArrayAtomic(indexFile, arr, true);
            SecurityPaths.restrict(indexFile);
        }
    }

    public List<MediaPlaylist> playlists() {
        synchronized (playlistsLock) {
            List<MediaPlaylist> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(playlistsFile);
                for (int i = 0; i < arr.length(); i++) {
                    MediaPlaylist list = MediaPlaylist.fromJson(arr.optJSONObject(i));
                    if (list != null) out.add(list);
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public MediaPlaylist getPlaylist(String id) {
        if (id == null) return null;
        synchronized (playlistsLock) {
            for (MediaPlaylist list : playlists()) {
                if (list.id.equals(id)) return list;
            }
            return null;
        }
    }

    public boolean savePlaylist(MediaPlaylist playlist, boolean creating) throws Exception {
        if (playlist == null || playlist.id.isEmpty() || playlist.name.isEmpty()) return false;
        synchronized (playlistsLock) {
            List<MediaPlaylist> all = playlists();
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(playlist.id)) {
                    all.set(i, MediaPlaylist.copy(playlist));
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (all.size() >= getConfig().maxPlaylists) return false;
                all.add(MediaPlaylist.copy(playlist));
            }
            persistPlaylists(all);
            return true;
        }
    }

    public void deletePlaylist(String id) throws Exception {
        if (id == null) return;
        synchronized (playlistsLock) {
            List<MediaPlaylist> all = playlists();
            JSONArray arr = new JSONArray();
            boolean changed = false;
            for (MediaPlaylist list : all) {
                if (list.id.equals(id)) changed = true;
                else arr.put(list.toJson());
            }
            if (changed) {
                JsonStorage.writeJsonArrayAtomic(playlistsFile, arr, true);
                SecurityPaths.restrict(playlistsFile);
            }
        }
    }

    public List<MediaPlayEntry> history(int limit) {
        int max = Math.max(1, Math.min(MediaServerConfig.MAX_HISTORY, limit));
        synchronized (historyLock) {
            List<MediaPlayEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(historyFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    MediaPlayEntry entry = MediaPlayEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) out.add(entry);
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> Long.compare(b.time, a.time));
            return out;
        }
    }

    public void append(MediaPlayEntry entry, int maxHistory) throws Exception {
        if (entry == null) return;
        int cap = Math.max(MediaServerConfig.MIN_HISTORY,
                Math.min(MediaServerConfig.MAX_HISTORY, maxHistory));
        synchronized (historyLock) {
            JSONArray arr = JsonStorage.readJsonArray(historyFile);
            arr.put(entry.toJson());
            if (arr.length() > cap) {
                JSONArray trimmed = new JSONArray();
                for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                arr = trimmed;
            }
            JsonStorage.writeJsonArrayAtomic(historyFile, arr, true);
            SecurityPaths.restrict(historyFile);
        }
    }

    public void clearHistory() throws Exception {
        synchronized (historyLock) {
            JsonStorage.writeJsonArrayAtomic(historyFile, new JSONArray(), true);
            SecurityPaths.restrict(historyFile);
        }
    }

    private List<MediaIndexEntry> readIndex() {
        List<MediaIndexEntry> out = new ArrayList<>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(indexFile);
            for (int i = 0; i < arr.length(); i++) {
                MediaIndexEntry entry = MediaIndexEntry.fromJson(arr.optJSONObject(i));
                if (entry != null) out.add(entry);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void persistPlaylists(List<MediaPlaylist> all) throws Exception {
        JSONArray arr = new JSONArray();
        for (MediaPlaylist list : all) arr.put(list.toJson());
        JsonStorage.writeJsonArrayAtomic(playlistsFile, arr, true);
        SecurityPaths.restrict(playlistsFile);
    }
}
