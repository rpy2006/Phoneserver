package com.yadaventerprise.phoneserver.data.remote;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

public final class RemoteSessionStore {

    /** Used only when a caller does not supply the configured idle timeout. */
    public static final long DEFAULT_IDLE_MS = 30L * 60L * 1000L;

    private static volatile RemoteSessionStore instance;

    private final File file;
    private final Object lock = new Object();
    private final Map<String, RemoteSession> sessions = new LinkedHashMap<>();
    private volatile boolean loaded;

    private RemoteSessionStore(File file) {
        this.file = file;
    }

    public static RemoteSessionStore get(Context context) {
        if (instance == null) {
            synchronized (RemoteSessionStore.class) {
                if (instance == null) {
                    instance = new RemoteSessionStore(RemotePaths.file(context, "sessions.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public Created create(String subjectType, String subjectId, long ttlMillis, String ip,
                          Iterable<String> granted, Iterable<String> denied) {
        if (subjectId == null || subjectId.isEmpty()) return null;
        String token = TokenUtil.generateToken();
        long now = System.currentTimeMillis();
        RemoteSession session = new RemoteSession();
        session.id = UUID.randomUUID().toString();
        session.tokenHash = TokenUtil.hash(token);
        session.subjectType = subjectType;
        session.subjectId = subjectId;
        session.createdAt = now;
        session.expiresAt = now + Math.max(60_000L, ttlMillis);
        session.lastSeenAt = now;
        session.ip = ip == null ? "" : ip;
        if (granted != null) {
            for (String permission : granted) {
                if (RemotePermissions.isValid(permission)) session.grantedPermissions.add(permission);
            }
        }
        if (denied != null) {
            for (String permission : denied) {
                if (RemotePermissions.isValid(permission)) session.deniedPermissions.add(permission);
            }
        }
        synchronized (lock) {
            ensureLoaded();
            prune(now);
            sessions.put(session.id, session);
            save();
        }
        return new Created(token, session.copy());
    }

    public RemoteSession verify(String token) {
        return verify(token, DEFAULT_IDLE_MS);
    }

    /** Verifies a bearer token and refreshes its idle clock only on success. */
    public RemoteSession verify(String token, long idleTimeoutMillis) {
        if (token == null || token.isEmpty()) return null;
        String hash = TokenUtil.hash(token);
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            prune(now);
            RemoteSession match = null;
            for (RemoteSession session : sessions.values()) {
                if (!session.tokenHash.isEmpty()
                        && TokenUtil.constantTimeEquals(session.tokenHash, hash)) {
                    match = session;
                    break;
                }
            }
            if (match == null || !match.isActive(now, idleTimeoutMillis)) {
                save();
                return null;
            }
            match.lastSeenAt = now;
            save();
            return match.copy();
        }
    }

    /**
     * Replaces a valid session's token without extending its absolute lifetime.
     * The old token hash is overwritten, so it is rejected on the next request.
     */
    public Created rotate(String token, long idleTimeoutMillis) {
        if (token == null || token.isEmpty()) return null;
        String hash = TokenUtil.hash(token);
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            prune(now);
            for (RemoteSession session : sessions.values()) {
                if (session.tokenHash.isEmpty()
                        || !TokenUtil.constantTimeEquals(session.tokenHash, hash)) continue;
                if (!session.isActive(now, idleTimeoutMillis)) {
                    save();
                    return null;
                }
                String rotated = TokenUtil.generateToken();
                session.tokenHash = TokenUtil.hash(rotated);
                session.lastSeenAt = now;
                save();
                return new Created(rotated, session.copy());
            }
        }
        return null;
    }

    public void touch(String id) {
        synchronized (lock) {
            RemoteSession session = sessions.get(id);
            if (session == null) return;
            session.lastSeenAt = System.currentTimeMillis();
            save();
        }
    }

    public void revoke(String id) {
        synchronized (lock) {
            RemoteSession session = sessions.get(id);
            if (session == null || session.revoked) return;
            session.revoked = true;
            save();
        }
    }

    public void revokeSubject(String subjectType, String subjectId) {
        revokeSubjectCount(subjectType, subjectId);
    }

    /** Revokes every session for one identity and returns how many were live. */
    public int revokeSubjectCount(String subjectType, String subjectId) {
        synchronized (lock) {
            int count = 0;
            for (RemoteSession session : sessions.values()) {
                if (subjectType.equals(session.subjectType) && subjectId.equals(session.subjectId)
                        && !session.revoked) {
                    session.revoked = true;
                    count++;
                }
            }
            if (count > 0) save();
            return count;
        }
    }

    /** Revokes one session only when it belongs to the supplied identity. */
    public boolean revokeForSubject(String id, String subjectType, String subjectId) {
        if (id == null || id.isEmpty()) return false;
        synchronized (lock) {
            RemoteSession session = sessions.get(id);
            if (session == null || session.revoked
                    || !subjectType.equals(session.subjectType)
                    || !subjectId.equals(session.subjectId)) return false;
            session.revoked = true;
            save();
            return true;
        }
    }

    /** Used by the local Security Center to end every remote session. */
    public int revokeAll() {
        synchronized (lock) {
            int count = 0;
            for (RemoteSession session : sessions.values()) {
                if (!session.revoked) {
                    session.revoked = true;
                    count++;
                }
            }
            if (count > 0) save();
            return count;
        }
    }

    public List<RemoteSession> all() {
        synchronized (lock) {
            ensureLoaded();
            List<RemoteSession> result = new ArrayList<>();
            for (RemoteSession session : sessions.values()) result.add(session.copy());
            return result;
        }
    }

    public RemoteSession get(String id) {
        synchronized (lock) {
            ensureLoaded();
            RemoteSession session = sessions.get(id);
            return session == null ? null : session.copy();
        }
    }

    public void clear() {
        synchronized (lock) {
            sessions.clear();
            loaded = true;
            save();
        }
    }

    private void prune(long now) {
        Iterator<Map.Entry<String, RemoteSession>> iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            RemoteSession session = iterator.next().getValue();
            if (session.expiresAt < now - 24L * 60L * 60L * 1000L) iterator.remove();
        }
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            JSONArray array = root.optJSONArray("sessions");
            if (array == null) return;
            for (int i = 0; i < array.length(); i++) {
                RemoteSession session = RemoteSession.fromJson(array.optJSONObject(i));
                if (!session.id.isEmpty()) sessions.put(session.id, session);
            }
        } catch (Exception e) {
            Log.w("RemoteSessionStore", "could not read sessions", e);
        }
    }

    private void save() {
        try {
            JSONArray array = new JSONArray();
            for (RemoteSession session : sessions.values()) array.put(session.toJson());
            JSONObject root = new JSONObject();
            RemoteJson.put(root, "version", 1);
            RemoteJson.put(root, "sessions", array);
            JsonStorage.writeJsonAtomic(file, root, true);
            com.yadaventerprise.phoneserver.data.security.SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("RemoteSessionStore", "could not save sessions", e);
        }
    }

    /** JSON safe to return to a client: never includes the token hash. */
    public static JSONObject publicJson(RemoteSession session, boolean current) {
        JSONObject json = new JSONObject();
        RemoteJson.put(json, "id", session.id);
        RemoteJson.put(json, "subjectType", session.subjectType);
        RemoteJson.put(json, "subjectId", session.subjectId);
        RemoteJson.put(json, "createdAt", session.createdAt);
        RemoteJson.put(json, "expiresAt", session.expiresAt);
        RemoteJson.put(json, "lastSeenAt", session.lastSeenAt);
        RemoteJson.put(json, "ip", session.ip);
        RemoteJson.put(json, "current", current);
        return json;
    }

    public static final class Created {
        public final String token;
        public final RemoteSession session;

        Created(String token, RemoteSession session) {
            this.token = token;
            this.session = session;
        }
    }
}
