package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AdminSessionStore {
    private static final String TAG = "AdminSessionStore";
    public static final long DEFAULT_TTL_MS = 12L * 60L * 60L * 1000L;
    public static final long DEFAULT_IDLE_MS = 30L * 60L * 1000L;
    private static final int MAX_SESSIONS = 50;

    private static volatile AdminSessionStore instance;
    private final File file;
    private final Object lock = new Object();
    private final List<AdminSession> sessions = new ArrayList<>();
    private volatile boolean loaded;

    private AdminSessionStore(File file) {
        this.file = file;
    }

    public static AdminSessionStore get(Context context) {
        if (instance == null) {
            synchronized (AdminSessionStore.class) {
                if (instance == null) {
                    instance = new AdminSessionStore(new File(SecurityPaths.securityDir(context), "admin-sessions.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public Created create(String ip, String userAgent, long ttlMs) {
        long now = System.currentTimeMillis();
        String token = TokenUtil.generateToken();
        String csrf = TokenUtil.generateToken();
        AdminSession session = new AdminSession();
        session.id = UUID.randomUUID().toString();
        session.tokenHash = TokenUtil.hash(token);
        session.csrfToken = csrf;
        session.createdAt = now;
        session.lastSeenAt = now;
        session.expiresAt = now + Math.max(60_000L, ttlMs);
        session.ip = ip == null ? "" : ip;
        session.userAgent = sanitizeUa(userAgent);
        synchronized (lock) {
            ensureLoaded();
            prune(now);
            sessions.add(session);
            trim();
            save();
        }
        Created c = new Created();
        c.token = token;
        c.session = session.copy();
        return c;
    }

    public AdminSession verify(String token, long idleTimeoutMs) {
        if (token == null || token.isEmpty()) return null;
        String hash = TokenUtil.hash(token);
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            prune(now);
            AdminSession match = null;
            for (AdminSession s : sessions) {
                if (s.tokenHash != null && TokenUtil.constantTimeEquals(s.tokenHash, hash)) {
                    match = s;
                    break;
                }
            }
            if (match == null || !match.isActive(now, idleTimeoutMs)) {
                if (match != null) save();
                return null;
            }
            match.lastSeenAt = now;
            save();
            return match.copy();
        }
    }

    public boolean revokeByToken(String token) {
        if (token == null || token.isEmpty()) return false;
        String hash = TokenUtil.hash(token);
        synchronized (lock) {
            ensureLoaded();
            boolean changed = false;
            for (AdminSession s : sessions) {
                if (!s.revoked && s.tokenHash != null && TokenUtil.constantTimeEquals(s.tokenHash, hash)) {
                    s.revoked = true;
                    changed = true;
                }
            }
            if (changed) save();
            return changed;
        }
    }

    /** Snapshot of stored sessions; callers must project out tokenHash and csrfToken. */
    public List<AdminSession> list() {
        synchronized (lock) {
            ensureLoaded();
            List<AdminSession> out = new ArrayList<>();
            for (AdminSession s : sessions) out.add(s.copy());
            return out;
        }
    }

    /** Revokes every active session except the one matching currentToken. */
    public int revokeOthers(String currentToken) {
        String currentHash = (currentToken == null || currentToken.isEmpty())
                ? null : TokenUtil.hash(currentToken);
        synchronized (lock) {
            ensureLoaded();
            int count = 0;
            for (AdminSession s : sessions) {
                if (s.revoked) continue;
                if (currentHash != null && s.tokenHash != null
                        && TokenUtil.constantTimeEquals(s.tokenHash, currentHash)) continue;
                s.revoked = true;
                count++;
            }
            if (count > 0) save();
            return count;
        }
    }

    public int revokeAll() {
        synchronized (lock) {
            ensureLoaded();
            int count = 0;
            for (AdminSession s : sessions) {
                if (!s.revoked) {
                    s.revoked = true;
                    count++;
                }
            }
            if (count > 0) save();
            return count;
        }
    }

    private void prune(long now) {
        Iterator<AdminSession> it = sessions.iterator();
        while (it.hasNext()) {
            AdminSession s = it.next();
            if (s.revoked && s.expiresAt < now - 24L * 60L * 60L * 1000L) it.remove();
            else if (s.expiresAt < now - 24L * 60L * 60L * 1000L) it.remove();
        }
    }

    private void trim() {
        while (sessions.size() > MAX_SESSIONS) sessions.remove(0);
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            JSONArray array = root.optJSONArray("sessions");
            if (array == null) return;
            for (int i = 0; i < array.length(); i++) {
                AdminSession s = AdminSession.fromJson(array.optJSONObject(i));
                if (s.id != null && !s.id.isEmpty()) sessions.add(s);
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read admin sessions", e);
        }
    }

    private void save() {
        try {
            JSONArray array = new JSONArray();
            for (AdminSession s : sessions) array.put(s.toJson());
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("sessions", array);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save admin sessions", e);
        }
    }

    private static String sanitizeUa(String ua) {
        if (ua == null) return "";
        String v = ua.trim();
        if (v.length() > 256) v = v.substring(0, 256);
        return v;
    }

    public static final class Created {
        public String token;
        public AdminSession session;
    }
}
