package com.yadaventerprise.phoneserver.data.mcp;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.developer.DeveloperPaths;
import java.io.File;
import org.json.JSONObject;

/** Encrypted, app-private MCP settings store. */
public final class McpSettingsStore {
    private static volatile McpSettingsStore instance;
    private final File file;
    private final Object lock = new Object();
    private McpSettings cached;

    private McpSettingsStore(File file) { this.file = file; }

    public static McpSettingsStore get(Context context) {
        if (instance == null) {
            synchronized (McpSettingsStore.class) {
                if (instance == null) {
                    instance = new McpSettingsStore(new File(DeveloperPaths.developerDir(context), "mcp-settings.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public McpSettings get() {
        synchronized (lock) {
            if (cached == null) {
                try {
                    cached = McpSettings.fromJson(JsonStorage.readJson(file));
                } catch (Exception e) {
                    cached = new McpSettings();
                }
            }
            return cached;
        }
    }

    public void save(McpSettings settings) {
        if (settings == null) settings = new McpSettings();
        synchronized (lock) {
            cached = settings;
            try {
                JsonStorage.writeJsonAtomic(file, settings.toJson(), true);
            } catch (Exception ignored) {
            }
        }
    }
}
