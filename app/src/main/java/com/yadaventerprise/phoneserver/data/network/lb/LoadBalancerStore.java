package com.yadaventerprise.phoneserver.data.network.lb;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.network.NetworkSecretStore;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted app-private store for gateway configuration, registered nodes and
 * cluster secrets. Secrets are never returned in plain API projections:
 * <ul>
 * <li>The gateway stores per-node shared secrets as Android Keystore ciphertext
 *     ({@code ks1:}) because it must authenticate outbound health probes.</li>
 * <li>This device's node role stores only the SHA-256 hash of its shared secret,
 *     so a local data extraction cannot recover the pairing secret.</li>
 * </ul>
 * The whole JSON sidecar is additionally encrypted by {@link JsonStorage}.
 */
public final class LoadBalancerStore {

    private static final String TAG = "LoadBalancerStore";
    private static final int MIN_SECRET_LENGTH = 16;
    private static volatile LoadBalancerStore instance;

    /** Allows pure-JVM tests to exercise persistence without Android Keystore. */
    public interface SecretCodec {
        String encrypt(String plain);
        String decrypt(String value);
    }

    private static final SecretCodec KEYSTORE_CODEC = new SecretCodec() {
        @Override
        public String encrypt(String plain) {
            return NetworkSecretStore.encrypt(plain);
        }

        @Override
        public String decrypt(String value) {
            return NetworkSecretStore.decrypt(value);
        }
    };

    private final File file;
    private final Object lock = new Object();
    private final SecretCodec codec;
    private boolean loaded;
    private LoadBalancerConfig config = new LoadBalancerConfig();
    private final List<LoadBalancerNode> nodes = new ArrayList<>();
    private final java.util.Map<String, String> gatewaySecrets = new java.util.HashMap<>();
    private String localNodeSecretHash = "";

    private LoadBalancerStore(File file, SecretCodec codec) {
        this.file = file;
        this.codec = codec;
    }

    public static LoadBalancerStore get(Context context) {
        if (instance == null) {
            synchronized (LoadBalancerStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new LoadBalancerStore(new File(dir, "load-balancer.json"), KEYSTORE_CODEC);
                }
            }
        }
        return instance;
    }

    /** Returns the initialized singleton, or null before the app has loaded it. */
    public static LoadBalancerStore getCurrent() {
        return instance;
    }

    /** Package/visibility-friendly constructor used by pure-JVM unit tests. */
    public static LoadBalancerStore forTests(File file, SecretCodec codec) {
        return new LoadBalancerStore(file, codec);
    }

    public static synchronized void reset() {
        instance = null;
    }

    public static String generateSecret() {
        return TokenUtil.generateToken();
    }

    public static boolean isStrongSecret(String value) {
        return value != null && value.trim().length() >= MIN_SECRET_LENGTH;
    }

    public synchronized LoadBalancerConfig config() {
        synchronized (lock) {
            ensureLoaded();
            return config.copy();
        }
    }

    public synchronized void saveConfig(LoadBalancerConfig next) {
        synchronized (lock) {
            ensureLoaded();
            config = next == null ? new LoadBalancerConfig() : next.copy();
            persist();
        }
    }

    public synchronized List<LoadBalancerNode> nodes() {
        synchronized (lock) {
            ensureLoaded();
            List<LoadBalancerNode> copy = new ArrayList<>();
            for (LoadBalancerNode node : nodes) copy.add(node.copy());
            return copy;
        }
    }

    public synchronized LoadBalancerNode findNode(String id) {
        synchronized (lock) {
            ensureLoaded();
            for (LoadBalancerNode node : nodes) {
                if (node.id.equals(id)) return node.copy();
            }
            return null;
        }
    }

    /** Persists fresh measured health state without touching credentials or config. */
    public synchronized void updateNodeHealth(LoadBalancerNode health) {
        if (health == null || health.id.isEmpty()) return;
        synchronized (lock) {
            ensureLoaded();
            for (int i = 0; i < nodes.size(); i++) {
                LoadBalancerNode existing = nodes.get(i);
                if (!existing.id.equals(health.id)) continue;
                // Only mutable health fields are copied. User-controlled fields
                // (host, port, weight, enabled, secret) cannot be overwritten
                // by a probe response.
                existing.healthStatus = health.healthStatus;
                existing.consecutiveFailures = health.consecutiveFailures;
                existing.lastCheckAt = health.lastCheckAt;
                existing.lastSuccessAt = health.lastSuccessAt;
                existing.lastError = health.lastError;
                existing.serverRunning = health.serverRunning;
                existing.serverName = health.serverName;
                existing.reportedNodeId = health.reportedNodeId;
                existing.uptimeMillis = health.uptimeMillis;
                existing.cpuPercent = health.cpuPercent;
                existing.ramPercent = health.ramPercent;
                existing.activeConnections = health.activeConnections;
                existing.requestCount = health.requestCount;
                existing.bytesIn = health.bytesIn;
                existing.bytesOut = health.bytesOut;
                existing.responseTimeMs = health.responseTimeMs;
                persist();
                return;
            }
        }
    }

    public synchronized String addNode(LoadBalancerNode node, String secret) {
        synchronized (lock) {
            ensureLoaded();
            if (node == null) return "Node details are required";
            String error = node.validate();
            if (error != null) return error;
            if (!isStrongSecret(secret)) return "Shared secret must be at least 16 characters";
            for (LoadBalancerNode existing : nodes) {
                if (existing.id.equals(node.id)) return "Node id already exists";
                if (existing.host.equals(node.host) && existing.port == node.port) {
                    return "A node with this address is already registered";
                }
            }
            nodes.add(node.copy());
            gatewaySecrets.put(node.id, codec.encrypt(secret.trim()));
            persist();
            return null;
        }
    }

    public synchronized String updateNode(LoadBalancerNode next) {
        synchronized (lock) {
            ensureLoaded();
            if (next == null) return "Node details are required";
            String error = next.validate();
            if (error != null) return error;
            for (int i = 0; i < nodes.size(); i++) {
                LoadBalancerNode existing = nodes.get(i);
                if (!existing.id.equals(next.id)) continue;
                LoadBalancerNode updated = next.copy();
                // Preserve measured health until the next live probe.
                updated.healthStatus = existing.healthStatus;
                updated.consecutiveFailures = existing.consecutiveFailures;
                updated.lastCheckAt = existing.lastCheckAt;
                updated.lastSuccessAt = existing.lastSuccessAt;
                updated.lastError = existing.lastError;
                updated.serverRunning = existing.serverRunning;
                updated.serverName = existing.serverName;
                updated.reportedNodeId = existing.reportedNodeId;
                updated.uptimeMillis = existing.uptimeMillis;
                updated.cpuPercent = existing.cpuPercent;
                updated.ramPercent = existing.ramPercent;
                updated.activeConnections = existing.activeConnections;
                updated.requestCount = existing.requestCount;
                updated.bytesIn = existing.bytesIn;
                updated.bytesOut = existing.bytesOut;
                updated.responseTimeMs = existing.responseTimeMs;
                nodes.set(i, updated);
                persist();
                return null;
            }
            return "Node not found";
        }
    }

    public synchronized void removeNode(String id) {
        synchronized (lock) {
            ensureLoaded();
            nodes.removeIf(node -> node.id.equals(id));
            gatewaySecrets.remove(id);
            persist();
        }
    }

    /** Returns the Keystore-encrypted secret for a node, or "" when absent. */
    public synchronized String encryptedNodeSecret(String id) {
        synchronized (lock) {
            ensureLoaded();
            String value = gatewaySecrets.get(id);
            return value == null ? "" : value;
        }
    }

    /** Decrypts the shared secret the gateway sends to authenticate a node probe. */
    public synchronized String nodeSecret(String id) {
        synchronized (lock) {
            ensureLoaded();
            String encoded = gatewaySecrets.get(id);
            if (encoded == null || encoded.isEmpty()) return "";
            try {
                return codec.decrypt(encoded);
            } catch (Exception e) {
                Log.w(TAG, "node secret could not be decrypted");
                return "";
            }
        }
    }

    public synchronized String setNodeSecret(String id, String secret) {
        synchronized (lock) {
            ensureLoaded();
            if (findNodeUnsafe(id) == null) return "Node not found";
            if (!isStrongSecret(secret)) return "Shared secret must be at least 16 characters";
            String trimmed = secret.trim();
            gatewaySecrets.put(id, codec.encrypt(trimmed));
            persist();
            return null;
        }
    }

    /** Configures this device's node role with a SHA-256 hash of the shared secret. */
    public synchronized String setLocalNodeSecret(String secret) {
        synchronized (lock) {
            ensureLoaded();
            if (!isStrongSecret(secret)) return "Shared secret must be at least 16 characters";
            localNodeSecretHash = TokenUtil.hash(secret.trim());
            persist();
            return null;
        }
    }

    public synchronized boolean hasLocalNodeSecret() {
        synchronized (lock) {
            ensureLoaded();
            return !localNodeSecretHash.isEmpty();
        }
    }

    public synchronized boolean verifyLocalNodeSecret(String candidate) {
        synchronized (lock) {
            ensureLoaded();
            if (localNodeSecretHash.isEmpty() || candidate == null || candidate.isEmpty()) return false;
            return TokenUtil.constantTimeEquals(TokenUtil.hash(candidate), localNodeSecretHash);
        }
    }

    private LoadBalancerNode findNodeUnsafe(String id) {
        for (LoadBalancerNode node : nodes) {
            if (node.id.equals(id)) return node;
        }
        return null;
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            config = LoadBalancerConfig.fromJson(root.optJSONObject("config"));
            JSONArray array = root.optJSONArray("nodes");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    LoadBalancerNode node = LoadBalancerNode.fromJson(array.optJSONObject(i));
                    if (!node.id.isEmpty() && node.validate() == null) nodes.add(node);
                }
            }
            JSONObject gateway = root.optJSONObject("gatewaySecrets");
            if (gateway != null) {
                java.util.Iterator<String> keys = gateway.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    String value = gateway.optString(key, "");
                    if (!value.isEmpty()) gatewaySecrets.put(key, value);
                }
            }
            localNodeSecretHash = root.optString("localNodeSecretHash", "");
        } catch (Exception e) {
            Log.w(TAG, "could not read load balancer configuration", e);
            config = new LoadBalancerConfig();
            nodes.clear();
            gatewaySecrets.clear();
            localNodeSecretHash = "";
        }
    }

    private void persist() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("config", config.toJson());
            JSONArray array = new JSONArray();
            for (LoadBalancerNode node : nodes) array.put(node.toJson());
            root.put("nodes", array);
            JSONObject gateway = new JSONObject();
            for (java.util.Map.Entry<String, String> entry : gatewaySecrets.entrySet()) {
                gateway.put(entry.getKey(), entry.getValue());
            }
            root.put("gatewaySecrets", gateway);
            root.put("localNodeSecretHash", localNodeSecretHash);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save load balancer configuration", e);
        }
    }
}
