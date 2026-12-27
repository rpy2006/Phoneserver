package com.yadaventerprise.phoneserver.data.hosting;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.security.SecretBox;
import com.yadaventerprise.phoneserver.data.security.SecuritySecretStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted JSON/file persistence for deployment configurations, state transitions,
 * and GitHub credentials. No SQL, no plaintext secrets on disk.
 */
public final class DeploymentStorage {

    public static final int MIN_INTERNAL_PORT = 19000;
    public static final int MAX_INTERNAL_PORT = 19999;
    public static final int MAX_DEPLOYMENTS = 50;
    private static final int MAX_EVENTS = 2000;

    private static volatile DeploymentStorage instance;
    private final File deploymentsFile;
    private final File eventsFile;
    private final File credentialFile;
    private final SecretBox secretBox;
    private final Object lock = new Object();

    public DeploymentStorage(File dir, SecretBox box) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.deploymentsFile = new File(dir, "deployments.json");
        this.eventsFile = new File(dir, "deployment-events.json");
        this.credentialFile = new File(dir, "github-credential.json");
        this.secretBox = box == null ? SecuritySecretStore.BOX : box;
    }

    public static DeploymentStorage get(Context context) {
        if (instance == null) {
            synchronized (DeploymentStorage.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "hosting");
                    instance = new DeploymentStorage(dir, SecuritySecretStore.BOX);
                }
            }
        }
        return instance;
    }

    /** Test seam: installs a storage backed by an injected secret box. */
    public static synchronized void setInstanceForTests(DeploymentStorage storage) {
        instance = storage;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public static boolean isValidId(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,64}");
    }

    public List<DeploymentConfig> list() {
        synchronized (lock) {
            List<DeploymentConfig> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(deploymentsFile);
                for (int i = 0; i < arr.length(); i++) {
                    DeploymentConfig c = DeploymentConfig.fromJson(arr.optJSONObject(i));
                    if (!c.id.isEmpty()) out.add(c);
                }
            } catch (Exception ignored) {
            }
            return Collections.unmodifiableList(out);
        }
    }

    public DeploymentConfig get(String id) {
        if (!isValidId(id)) return null;
        synchronized (lock) {
            for (DeploymentConfig c : list()) {
                if (c.id.equals(id)) return c;
            }
            return null;
        }
    }

    public boolean save(DeploymentConfig config, boolean creating) {
        if (config == null || !isValidId(config.id)) return false;
        synchronized (lock) {
            try {
                List<DeploymentConfig> all = new ArrayList<>(list());
                int idx = -1;
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).id.equals(config.id)) {
                        idx = i;
                        break;
                    }
                }
                if (idx < 0 && creating && all.size() >= MAX_DEPLOYMENTS) return false;
                config.updatedAt = System.currentTimeMillis();
                if (config.createdAt <= 0) config.createdAt = config.updatedAt;
                JSONArray arr = new JSONArray();
                for (DeploymentConfig c : all) arr.put(c.toJson(true));
                if (idx >= 0) arr.put(idx, config.toJson(true));
                else arr.put(config.toJson(true));
                JsonStorage.writeJsonArrayAtomic(deploymentsFile, arr, true);
                SecurityPaths.restrict(deploymentsFile);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    public void delete(String id) {
        if (!isValidId(id)) return;
        synchronized (lock) {
            JSONArray arr = new JSONArray();
            boolean changed = false;
            for (DeploymentConfig c : list()) {
                if (c.id.equals(id)) changed = true;
                else arr.put(c.toJson(true));
            }
            if (changed) {
                try {
                    JsonStorage.writeJsonArrayAtomic(deploymentsFile, arr, true);
                    SecurityPaths.restrict(deploymentsFile);
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Persists a state transition with reason; returns false for an unknown deployment. */
    public boolean transition(String id, DeploymentStatus status, String reason) {
        return transition(id, status, reason, null);
    }

    public boolean transition(String id, DeploymentStatus status, String reason, DeploymentConfig config) {
        if (!isValidId(id) || status == null) return false;
        synchronized (lock) {
            DeploymentConfig target = config != null ? config : get(id);
            if (target == null) return false;
            DeploymentStatus previous = target.status;
            target.status = status;
            target.updatedAt = System.currentTimeMillis();
            try {
                save(target, false);
                JSONArray events = readAllEvents();
                JSONObject e = new JSONObject();
                e.put("at", target.updatedAt);
                e.put("deploymentId", id);
                e.put("from", previous == null ? "" : previous.name());
                e.put("to", status.name());
                e.put("reason", SecretRedactor.redact(reason, envSecrets(target)));
                events.put(e);
                while (events.length() > MAX_EVENTS) events.remove(0);
                JsonStorage.writeJsonArrayAtomic(eventsFile, events, false);
                SecurityPaths.restrict(eventsFile);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    private JSONArray readAllEvents() {
        try {
            return JsonStorage.readJsonArray(eventsFile);
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    public JSONArray events(String id) {
        JSONArray out = new JSONArray();
        if (!isValidId(id)) return out;
        synchronized (lock) {
            JSONArray all = readAllEvents();
            for (int i = 0; i < all.length(); i++) {
                JSONObject e = all.optJSONObject(i);
                if (e != null && id.equals(e.optString("deploymentId", ""))) out.put(e);
            }
        }
        return out;
    }

    public JSONArray allEvents(int limit) {
        JSONArray out = new JSONArray();
        synchronized (lock) {
            JSONArray all = readAllEvents();
            int count = Math.max(1, Math.min(MAX_EVENTS, limit));
            for (int i = Math.max(0, all.length() - count); i < all.length(); i++) {
                JSONObject e = all.optJSONObject(i);
                if (e != null) out.put(e);
            }
        }
        return out;
    }

    /** Stores only Keystore-encrypted ciphertext for the GitHub personal access token. */
    public boolean setGitHubToken(String token) {
        synchronized (lock) {
            try {
                String ciphertext = secretBox.encrypt(token == null ? "" : token.trim());
                JSONObject root = new JSONObject().put("token", ciphertext);
                JsonStorage.writeJsonAtomic(credentialFile, root, false);
                SecurityPaths.restrict(credentialFile);
                return !ciphertext.isEmpty();
            } catch (Exception e) {
                return false;
            }
        }
    }

    public String getGitHubToken() {
        synchronized (lock) {
            try {
                String ciphertext = JsonStorage.readJson(credentialFile).optString("token", "");
                return secretBox.decrypt(ciphertext);
            } catch (Exception ignored) {
                return "";
            }
        }
    }

    public boolean hasGitHubToken() {
        return !getGitHubToken().isEmpty();
    }

    public void removeGitHubToken() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonAtomic(credentialFile, new JSONObject().put("token", ""), false);
                SecurityPaths.restrict(credentialFile);
            } catch (Exception ignored) {
            }
        }
    }

    /** Allocates a free internal loopback port that no deployment config already claims. */
    public int allocatePort() {
        Collection<Integer> used = new ArrayList<>();
        for (DeploymentConfig c : list()) {
            if (c.internalPort > 0) used.add(c.internalPort);
        }
        for (int port = MIN_INTERNAL_PORT; port <= MAX_INTERNAL_PORT; port++) {
            if (!used.contains(port) && isPortAvailable(port, "")) return port;
        }
        return 0;
    }

    public boolean isPortAvailable(int port, String exceptDeploymentId) {
        if (port < 1 || port > 65535) return false;
        if (port == 8080 || port == 8443 || port == 8090 || port == 4040) return false;
        for (DeploymentConfig c : list()) {
            if (c.internalPort == port && !c.id.equals(exceptDeploymentId)) return false;
        }
        try (ServerSocket probe = new ServerSocket()) {
            probe.setReuseAddress(false);
            probe.bind(new InetSocketAddress("127.0.0.1", port), 1);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static List<String> envSecrets(DeploymentConfig config) {
        List<String> out = new ArrayList<>();
        if (config != null) {
            out.addAll(config.env.values());
        }
        return out;
    }
}
