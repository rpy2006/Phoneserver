package com.yadaventerprise.phoneserver.data.mcp;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.developer.DeveloperPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded, expiring, single-use confirmation challenges. */
public final class McpConfirmationStore {
    private static final int MAX_ENTRIES = 100;
    private static volatile McpConfirmationStore instance;
    private final File file;
    private final Object lock = new Object();
    private List<Pending> pending;

    private McpConfirmationStore(File file) { this.file = file; }

    public static McpConfirmationStore get(Context context) {
        if (instance == null) {
            synchronized (McpConfirmationStore.class) {
                if (instance == null) {
                    instance = new McpConfirmationStore(new File(DeveloperPaths.developerDir(context), "mcp-confirmations.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public String issue(String owner, String tool, String argumentsHash, long nowMs) {
        synchronized (lock) {
            ensureLoaded();
            cleanup(nowMs);
            Pending entry = new Pending();
            entry.challenge = UUID.randomUUID().toString();
            entry.owner = owner == null ? "" : owner;
            entry.tool = tool == null ? "" : tool;
            entry.argumentsHash = argumentsHash == null ? "" : argumentsHash;
            entry.expiresAt = nowMs + McpConfirmation.TTL_MS;
            pending.add(0, entry);
            while (pending.size() > MAX_ENTRIES) pending.remove(pending.size() - 1);
            persist();
            return entry.challenge;
        }
    }

    public boolean consume(String challenge, String owner, String tool, String argumentsHash, long nowMs) {
        if (challenge == null || challenge.trim().isEmpty()) return false;
        synchronized (lock) {
            ensureLoaded();
            cleanup(nowMs);
            for (Iterator<Pending> it = pending.iterator(); it.hasNext();) {
                Pending entry = it.next();
                if (challenge.equals(entry.challenge)
                        && nullSafeEquals(owner, entry.owner)
                        && nullSafeEquals(tool, entry.tool)
                        && nullSafeEquals(argumentsHash, entry.argumentsHash)) {
                    it.remove();
                    persist();
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean nullSafeEquals(String a, String b) {
        return (a == null ? "" : a).equals(b == null ? "" : b);
    }

    private void cleanup(long nowMs) {
        for (Iterator<Pending> it = pending.iterator(); it.hasNext();) {
            if (it.next().expiresAt <= nowMs) it.remove();
        }
    }

    private void ensureLoaded() {
        if (pending != null) return;
        pending = new ArrayList<>();
        try {
            JSONArray array = JsonStorage.readJson(file).optJSONArray("challenges");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    Pending entry = new Pending();
                    entry.challenge = item.optString("challenge", "");
                    entry.owner = item.optString("owner", "");
                    entry.tool = item.optString("tool", "");
                    entry.argumentsHash = item.optString("argumentsHash", "");
                    entry.expiresAt = item.optLong("expiresAt", 0);
                    if (!entry.challenge.isEmpty()) pending.add(entry);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void persist() {
        try {
            JSONArray array = new JSONArray();
            for (Pending entry : pending) {
                array.put(new JSONObject()
                        .put("challenge", entry.challenge)
                        .put("owner", entry.owner)
                        .put("tool", entry.tool)
                        .put("argumentsHash", entry.argumentsHash)
                        .put("expiresAt", entry.expiresAt));
            }
            JsonStorage.writeJsonAtomic(file, new JSONObject().put("challenges", array), true);
        } catch (Exception ignored) {
        }
    }

    private static final class Pending {
        String challenge;
        String owner;
        String tool;
        String argumentsHash;
        long expiresAt;
    }
}
