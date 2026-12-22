package com.yadaventerprise.phoneserver.data.modules.notifications;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private config and bounded history for the Notification Hub. */
public final class NotificationHubStore {

    private static volatile NotificationHubStore instance;
    private final File configFile;
    private final File historyFile;
    private final Object lock = new Object();

    private NotificationHubStore(File dir) {
        com.yadaventerprise.phoneserver.data.storage.StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "notification-hub-config.json");
        this.historyFile = new File(dir, "notification-hub-history.json");
    }

    public static NotificationHubStore get(Context context) {
        if (instance == null) {
            synchronized (NotificationHubStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new NotificationHubStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public NotificationHubConfig getConfig() {
        synchronized (lock) {
            try {
                return NotificationHubConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new NotificationHubConfig();
            }
        }
    }

    public void saveConfig(NotificationHubConfig config) throws Exception {
        if (config == null) return;
        synchronized (lock) {
            try {
                JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
                SecurityPaths.restrict(configFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not save notification hub config", e);
            }
        }
    }

    public List<NotificationHubEntry> history(int limit) {
        int max = Math.max(1, Math.min(500, limit));
        synchronized (lock) {
            List<NotificationHubEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(historyFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) {
                        NotificationHubEntry entry = NotificationHubEntry.fromJson(o);
                        if (entry != null) out.add(entry);
                    }
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> Long.compare(b.time, a.time));
            return out;
        }
    }

    public void append(NotificationHubEntry entry, int maxHistory) throws Exception {
        if (entry == null) return;
        int cap = Math.max(NotificationHubConfig.MIN_HISTORY,
                Math.min(NotificationHubConfig.MAX_HISTORY, maxHistory));
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(historyFile);
                arr.put(entry.toJson());
                if (arr.length() > cap) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(historyFile, arr, true);
                SecurityPaths.restrict(historyFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not save notification history", e);
            }
        }
    }

    public void clearHistory() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(historyFile, new JSONArray(), true);
                SecurityPaths.restrict(historyFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not clear notification history", e);
            }
        }
    }
}
