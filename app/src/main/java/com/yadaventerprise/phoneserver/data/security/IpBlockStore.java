package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Persistent IP access rules used by the HTTP server before routing. */
public final class IpBlockStore {

    public static final String ACTION_BLOCK = "block";
    public static final String ACTION_ALLOW = "allow";
    private static final String TAG = "IpBlockStore";
    private static volatile IpBlockStore instance;

    private final File file;
    private final Object lock = new Object();
    private final Map<String, Block> blocks = new LinkedHashMap<>();
    private volatile boolean loaded;

    public IpBlockStore(File file) {
        this.file = file;
    }

    public static IpBlockStore get(Context context) {
        if (instance == null) {
            synchronized (IpBlockStore.class) {
                if (instance == null) instance = new IpBlockStore(SecurityPaths.blockedIps(context));
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public boolean isBlocked(String ip) {
        if (ip == null || ip.trim().isEmpty() || isLoopback(ip)) return false;
        synchronized (lock) {
            ensureLoaded();
            pruneExpiredLocked(System.currentTimeMillis());
            boolean blocked = false;
            for (Block block : blocks.values()) {
                if (!block.matches(ip)) continue;
                if (ACTION_ALLOW.equals(block.action)) return false;
                if (ACTION_BLOCK.equals(block.action)) blocked = true;
            }
            return blocked;
        }
    }

    public void block(String ip, String reason, long durationMs, String blockedBy) {
        addRule(ip, ACTION_BLOCK, reason, durationMs, blockedBy);
    }

    public Block addRule(String value, String action, String reason, long durationMs, String createdBy) {
        Block normalized = normalizeRule(value, action, reason, durationMs, createdBy);
        if (normalized == null) return null;
        if (ACTION_BLOCK.equals(normalized.action) && matchesLoopback(normalized.value)) return null;
        synchronized (lock) {
            ensureLoaded();
            pruneExpiredLocked(System.currentTimeMillis());
            blocks.put(normalized.key(), normalized);
            save();
            return normalized.copy();
        }
    }

    public void unblock(String ip) {
        if (ip == null) return;
        String normalized = normalize(ip);
        if (normalized.isEmpty()) return;
        synchronized (lock) {
            ensureLoaded();
            boolean changed = false;
            java.util.Iterator<Map.Entry<String, Block>> it = blocks.entrySet().iterator();
            while (it.hasNext()) {
                Block block = it.next().getValue();
                if (block == null) continue;
                if (normalized.equals(normalize(block.value)) || normalized.equals(normalize(block.ip))) {
                    it.remove();
                    changed = true;
                }
            }
            // Legacy key fallback.
            if (blocks.remove(normalized) != null) changed = true;
            if (changed) save();
        }
    }

    public boolean remove(String key) {
        if (key == null || key.trim().isEmpty()) return false;
        synchronized (lock) {
            ensureLoaded();
            boolean removed = blocks.remove(key) != null;
            if (removed) save();
            return removed;
        }
    }

    public List<Block> list() {
        List<Block> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            pruneExpiredLocked(now);
            for (Block block : blocks.values()) result.add(block.copy());
        }
        Collections.sort(result, new Comparator<Block>() {
            @Override
            public int compare(Block a, Block b) {
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        return result;
    }

    public int countActive() {
        int count = 0;
        for (Block block : list()) {
            if (ACTION_BLOCK.equals(block.action)) count++;
        }
        return count;
    }

    private void pruneExpiredLocked(long now) {
        boolean changed = false;
        java.util.Iterator<Map.Entry<String, Block>> it = blocks.entrySet().iterator();
        while (it.hasNext()) {
            Block block = it.next().getValue();
            if (block.expiresAt > 0 && block.expiresAt <= now) {
                it.remove();
                changed = true;
            }
        }
        if (changed) save();
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject json = JsonStorage.readJson(file);
            JSONArray array = json.optJSONArray("blocks");
            if (array == null) return;
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                Block block = Block.fromJson(item);
                if (block.value == null || block.value.isEmpty()) continue;
                blocks.put(block.key(), block);
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read IP rules", e);
        }
    }

    private void save() {
        try {
            JSONArray array = new JSONArray();
            for (Block block : blocks.values()) array.put(block.toJson());
            JSONObject json = new JSONObject();
            json.put("version", 2);
            json.put("blocks", array);
            JsonStorage.writeJsonAtomic(file, json, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save IP rules", e);
        }
    }

    private static Block normalizeRule(String value, String action, String reason, long durationMs, String createdBy) {
        if (value == null) return null;
        String normalizedValue = normalize(value);
        if (normalizedValue.isEmpty()) return null;
        String normalizedAction = ACTION_ALLOW.equalsIgnoreCase(action) ? ACTION_ALLOW : ACTION_BLOCK;
        boolean cidr = normalizedValue.contains("/");
        if (cidr) {
            if (!isValidCidr(normalizedValue)) return null;
        } else {
            if (!isValidIp(normalizedValue)) return null;
        }
        long now = System.currentTimeMillis();
        Block block = new Block();
        block.value = normalizedValue;
        block.action = normalizedAction;
        block.reason = reason == null ? "" : reason.trim();
        block.createdAt = now;
        block.expiresAt = durationMs > 0 ? now + durationMs : 0;
        block.blockedBy = createdBy == null || createdBy.trim().isEmpty() ? "app" : createdBy.trim();
        return block;
    }

    private static String normalize(String ip) {
        return ip == null ? "" : ip.trim().toLowerCase(Locale.US);
    }

    public static boolean isValidIp(String ip) {
        if (ip == null) return false;
        String value = ip.trim();
        if (value.isEmpty() || value.length() > 64) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F') || c == '.' || c == ':' || c == '%';
            if (!allowed) return false;
        }
        if (value.contains(":")) return true;
        return isValidIpv4(value);
    }

    public static boolean isValidRule(String value) {
        if (value == null) return false;
        String v = normalize(value);
        return v.contains("/") ? isValidCidr(v) : isValidIp(v);
    }

    public static boolean isValidCidr(String value) {
        if (value == null) return false;
        String v = value.trim();
        int slash = v.indexOf('/');
        if (slash <= 0 || slash != v.lastIndexOf('/')) return false;
        String ip = v.substring(0, slash).trim();
        String prefixText = v.substring(slash + 1).trim();
        if (!isValidIpv4(ip)) return false;
        try {
            int prefix = Integer.parseInt(prefixText);
            return prefix >= 0 && prefix <= 32;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean isValidIpv4(String ip) {
        if (ip == null) return false;
        String[] parts = ip.trim().split("\\.");
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) return false;
            for (int i = 0; i < part.length(); i++) {
                if (part.charAt(i) < '0' || part.charAt(i) > '9') return false;
            }
            try {
                int n = Integer.parseInt(part);
                if (n < 0 || n > 255) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    public static boolean matches(String ruleValue, String ip) {
        if (ruleValue == null || ip == null) return false;
        String rule = normalize(ruleValue);
        String candidate = normalize(ip);
        if (rule.isEmpty() || candidate.isEmpty()) return false;
        if (!rule.contains("/")) return rule.equals(candidate);
        if (!isValidIpv4(candidate) || !isValidCidr(rule)) return false;
        int slash = rule.indexOf('/');
        long ruleIp = ipv4ToLong(rule.substring(0, slash));
        long candidateIp = ipv4ToLong(candidate);
        int prefix = Integer.parseInt(rule.substring(slash + 1));
        long mask = prefix == 0 ? 0L : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
        return (ruleIp & mask) == (candidateIp & mask);
    }

    private static long ipv4ToLong(String ip) {
        String[] parts = ip.trim().split("\\.");
        long result = 0;
        for (String part : parts) {
            result = (result << 8) | (Integer.parseInt(part) & 0xff);
        }
        return result & 0xffffffffL;
    }

    public static boolean matchesLoopback(String ruleValue) {
        String v = normalize(ruleValue);
        if (v.isEmpty()) return false;
        if (!v.contains("/")) return isLoopback(v);
        // Conservative: reject CIDRs that include loopback.
        return matches(v, "127.0.0.1") || matches(v, "127.0.0.2");
    }

    public static boolean isLoopback(String ip) {
        if (ip == null) return true;
        String value = ip.trim().toLowerCase(Locale.US);
        return value.equals("localhost") || value.equals("::1") || value.equals("0:0:0:0:0:0:0:1")
                || value.startsWith("127.") || value.startsWith("::ffff:127.");
    }

    public static class Block {
        public String value = "";
        public String action = ACTION_BLOCK;
        public String reason = "";
        public long createdAt;
        public long expiresAt;
        public String blockedBy = "app";

        /** Backward-compatible alias used by older callers/UI. */
        public String ip = "";

        public boolean isPermanent() {
            return expiresAt <= 0;
        }

        public boolean isAllow() {
            return ACTION_ALLOW.equals(action);
        }

        public String key() {
            return action + "|" + normalize(value);
        }

        public boolean matches(String candidateIp) {
            return IpBlockStore.matches(value, candidateIp);
        }

        Block copy() {
            Block b = new Block();
            b.value = value;
            b.action = action;
            b.reason = reason;
            b.createdAt = createdAt;
            b.expiresAt = expiresAt;
            b.blockedBy = blockedBy;
            b.ip = value;
            return b;
        }

        JSONObject toJson() throws Exception {
            JSONObject json = new JSONObject();
            json.put("value", value);
            json.put("ip", value); // compatibility
            json.put("action", action);
            json.put("reason", reason);
            json.put("createdAt", createdAt);
            json.put("expiresAt", expiresAt);
            json.put("blockedBy", blockedBy);
            return json;
        }

        static Block fromJson(JSONObject json) {
            Block block = new Block();
            block.value = normalize(json.optString("value", json.optString("ip", "")));
            block.ip = block.value;
            block.action = ACTION_ALLOW.equalsIgnoreCase(json.optString("action", ACTION_BLOCK))
                    ? ACTION_ALLOW : ACTION_BLOCK;
            block.reason = json.optString("reason", "");
            block.createdAt = json.optLong("createdAt", 0);
            block.expiresAt = json.optLong("expiresAt", 0);
            block.blockedBy = json.optString("blockedBy", "app");
            return block;
        }
    }
}
