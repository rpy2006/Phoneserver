package com.yadaventerprise.phoneserver.data.hosting;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Redacted, append-only deployment logs confined to the app-private hosting directory. */
public final class DeploymentLogger {

    public static final int MAX_LINES = 400;
    public static final int MAX_LINE_CHARS = 600;

    private final File logDir;
    private final Object lock = new Object();

    public DeploymentLogger(File logDir) {
        StorageLayout.ensure(logDir);
        SecurityPaths.restrict(logDir);
        this.logDir = logDir;
    }

    public static DeploymentLogger forContext(Context context) {
        File dir = new File(context.getApplicationContext().getFilesDir(), "hosting/logs");
        return new DeploymentLogger(dir);
    }

    public void append(String deploymentId, String level, String message, Collection<String> secrets) {
        if (!DeploymentStorage.isValidId(deploymentId) || message == null) return;
        String clean = SecretRedactor.redact(message, secrets);
        if (clean.length() > MAX_LINE_CHARS) clean = clean.substring(0, MAX_LINE_CHARS) + "…";
        if (clean.isEmpty()) return;
        JSONObject entry = new JSONObject();
        try {
            entry.put("at", System.currentTimeMillis());
            entry.put("level", level == null ? "INFO" : level.toUpperCase(Locale.US));
            entry.put("message", clean);
        } catch (Exception ignored) {
            return;
        }
        synchronized (lock) {
            File file = fileFor(deploymentId);
            if (file == null) return;
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                while (arr.length() >= MAX_LINES) arr.remove(0);
                arr.put(entry);
                JsonStorage.writeJsonArrayAtomic(file, arr, false);
                SecurityPaths.restrict(file);
            } catch (Exception ignored) {
            }
        }
    }

    public void info(String deploymentId, String message, String... secrets) {
        append(deploymentId, "INFO", message, java.util.Arrays.asList(secrets));
    }

    public void error(String deploymentId, String message, String... secrets) {
        append(deploymentId, "ERROR", message, java.util.Arrays.asList(secrets));
    }

    public void info(String deploymentId, String message, Collection<String> secrets) {
        append(deploymentId, "INFO", message, secrets);
    }

    public void error(String deploymentId, String message, Collection<String> secrets) {
        append(deploymentId, "ERROR", message, secrets);
    }

    public JSONArray read(String deploymentId, int limit) {
        synchronized (lock) {
            File file = fileFor(deploymentId);
            if (file == null) return new JSONArray();
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                int max = Math.max(1, Math.min(MAX_LINES, limit));
                JSONArray out = new JSONArray();
                for (int i = Math.max(0, arr.length() - max); i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) out.put(item);
                }
                return out;
            } catch (Exception e) {
                return new JSONArray();
            }
        }
    }

    public void clear(String deploymentId) {
        synchronized (lock) {
            File file = fileFor(deploymentId);
            if (file != null && file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    public List<String> lines(String deploymentId, int limit) {
        JSONArray arr = read(deploymentId, limit);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item != null) out.add(item.optString("message", ""));
        }
        return Collections.unmodifiableList(out);
    }

    private File fileFor(String deploymentId) {
        if (!DeploymentStorage.isValidId(deploymentId)) return null;
        File file = PathGuard.safeResolve(logDir, deploymentId + ".json");
        return file != null && PathGuard.isInside(logDir, file) ? file : null;
    }
}
