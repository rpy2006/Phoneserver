package com.yadaventerprise.phoneserver.data.modules.photo;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Encrypted configuration and incremental media index for Photo Backup. */
public final class PhotoBackupStore {

    public static final int MIN_ITEMS_PER_RUN = 1;
    public static final int MAX_ITEMS_PER_RUN = 500;
    public static final int MAX_INDEX_ENTRIES = 20000;

    public static class PhotoBackupConfig {
        public boolean enabled;
        public String projectId = "";
        public String folderPath = "Photo Backup";
        public boolean includeVideos;
        public boolean wifiOnly = true;
        public int maxItemsPerRun = 50;
        public long lastRunAt;
        public String lastStatus = "";
        public int lastBackedUpCount;
        public int totalBackedUp;

        public JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("enabled", enabled);
            json.put("projectId", projectId);
            json.put("folderPath", folderPath);
            json.put("includeVideos", includeVideos);
            json.put("wifiOnly", wifiOnly);
            json.put("maxItemsPerRun", maxItemsPerRun);
            json.put("lastRunAt", lastRunAt);
            json.put("lastStatus", lastStatus);
            json.put("lastBackedUpCount", lastBackedUpCount);
            json.put("totalBackedUp", totalBackedUp);
            return json;
        }

        public static PhotoBackupConfig fromJson(JSONObject json) {
            PhotoBackupConfig config = new PhotoBackupConfig();
            if (json == null) return config;
            config.enabled = json.optBoolean("enabled", false);
            config.projectId = json.optString("projectId", "").trim();
            config.folderPath = json.optString("folderPath", config.folderPath).trim();
            config.includeVideos = json.optBoolean("includeVideos", false);
            config.wifiOnly = json.optBoolean("wifiOnly", true);
            config.maxItemsPerRun = Math.max(MIN_ITEMS_PER_RUN,
                    Math.min(MAX_ITEMS_PER_RUN, json.optInt("maxItemsPerRun", 50)));
            config.lastRunAt = Math.max(0, json.optLong("lastRunAt", 0));
            String status = SystemLogSanitizer.sanitize(json.optString("lastStatus", ""));
            config.lastStatus = status.length() > 200 ? status.substring(0, 200) : status;
            config.lastBackedUpCount = Math.max(0, json.optInt("lastBackedUpCount", 0));
            config.totalBackedUp = Math.max(0, json.optInt("totalBackedUp", 0));
            return config;
        }

        public static PhotoBackupConfig copy(PhotoBackupConfig source) {
            if (source == null) return new PhotoBackupConfig();
            PhotoBackupConfig copy = new PhotoBackupConfig();
            copy.enabled = source.enabled;
            copy.projectId = source.projectId;
            copy.folderPath = source.folderPath;
            copy.includeVideos = source.includeVideos;
            copy.wifiOnly = source.wifiOnly;
            copy.maxItemsPerRun = source.maxItemsPerRun;
            copy.lastRunAt = source.lastRunAt;
            copy.lastStatus = source.lastStatus;
            copy.lastBackedUpCount = source.lastBackedUpCount;
            copy.totalBackedUp = source.totalBackedUp;
            return copy;
        }
    }

    public static class BackupEntry {
        public String mediaId = "";
        public String fileId = "";
        public String name = "";
        public String mimeType = "";
        public String checksum = "";
        public long sizeBytes;
        public long dateModified;
        public long backedUpAt;

        public JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("mediaId", mediaId);
            json.put("fileId", fileId);
            json.put("name", name);
            json.put("mimeType", mimeType);
            json.put("checksum", checksum);
            json.put("sizeBytes", sizeBytes);
            json.put("dateModified", dateModified);
            json.put("backedUpAt", backedUpAt);
            return json;
        }

        public static BackupEntry fromJson(JSONObject json) {
            if (json == null) return null;
            BackupEntry entry = new BackupEntry();
            entry.mediaId = json.optString("mediaId", "");
            entry.fileId = json.optString("fileId", "");
            entry.name = json.optString("name", "");
            entry.mimeType = json.optString("mimeType", "");
            entry.checksum = json.optString("checksum", "");
            entry.sizeBytes = Math.max(0, json.optLong("sizeBytes", 0));
            entry.dateModified = Math.max(0, json.optLong("dateModified", 0));
            entry.backedUpAt = Math.max(0, json.optLong("backedUpAt", 0));
            return entry.isEmpty() ? null : entry;
        }

        public boolean isEmpty() {
            return mediaId.isEmpty() && fileId.isEmpty();
        }
    }

    private static volatile PhotoBackupStore instance;
    private final File configFile;
    private final File indexFile;
    private final Object lock = new Object();

    private PhotoBackupStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "photo-backup-config.json");
        this.indexFile = new File(dir, "photo-backup-index.json");
    }

    public static PhotoBackupStore get(Context context) {
        if (instance == null) {
            synchronized (PhotoBackupStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new PhotoBackupStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public PhotoBackupConfig getConfig() {
        synchronized (lock) {
            try {
                return PhotoBackupConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new PhotoBackupConfig();
            }
        }
    }

    public void saveConfig(PhotoBackupConfig config) throws Exception {
        if (config == null) return;
        synchronized (lock) {
            try {
                JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
                SecurityPaths.restrict(configFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not save photo backup config", e);
            }
        }
    }

    /** Returns the index keyed by media id, newest first. */
    public Map<String, BackupEntry> index() {
        synchronized (lock) {
            Map<String, BackupEntry> out = new LinkedHashMap<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(indexFile);
                for (int i = 0; i < arr.length(); i++) {
                    BackupEntry entry = BackupEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null && !entry.mediaId.isEmpty()) out.put(entry.mediaId, entry);
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public BackupEntry findByChecksum(String checksum) {
        if (checksum == null || checksum.isEmpty()) return null;
        for (BackupEntry entry : index().values()) {
            if (checksum.equalsIgnoreCase(entry.checksum)) return entry;
        }
        return null;
    }

    public void upsertEntry(BackupEntry entry) throws Exception {
        if (entry == null || entry.mediaId.isEmpty()) return;
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(indexFile);
                JSONArray next = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null || !entry.mediaId.equals(o.optString("mediaId", ""))) next.put(o);
                }
                next.put(entry.toJson());
                while (next.length() > MAX_INDEX_ENTRIES) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = 1; i < next.length(); i++) trimmed.put(next.opt(i));
                    next = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(indexFile, next, true);
                SecurityPaths.restrict(indexFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not save photo backup index", e);
            }
        }
    }

    public List<BackupEntry> entries() {
        return new ArrayList<>(index().values());
    }

    public void clearIndex() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(indexFile, new JSONArray(), true);
                SecurityPaths.restrict(indexFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not clear photo backup index", e);
            }
        }
    }
}
