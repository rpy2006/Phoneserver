package com.yadaventerprise.phoneserver.data.network.proxy;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private storage for reverse-proxy settings and rules. */
public final class ProxyRuleStore {
    private static final String TAG = "ProxyRuleStore";
    private static volatile ProxyRuleStore instance;

    private final File file;
    private final Object lock = new Object();
    private boolean enabled;
    private List<ProxyRule> rules = new ArrayList<>();

    private ProxyRuleStore(File file) {
        this.file = file;
    }

    public static ProxyRuleStore get(Context context) {
        if (instance == null) {
            synchronized (ProxyRuleStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new ProxyRuleStore(new File(dir, "proxy-rules.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public synchronized boolean isEnabled() {
        synchronized (lock) {
            ensureLoaded();
            return enabled;
        }
    }

    public synchronized void setEnabled(boolean value) {
        synchronized (lock) {
            ensureLoaded();
            enabled = value;
            persist();
        }
    }

    public synchronized List<ProxyRule> list() {
        synchronized (lock) {
            ensureLoaded();
            List<ProxyRule> copy = new ArrayList<>();
            for (ProxyRule rule : rules) copy.add(rule.copy());
            return copy;
        }
    }

    public synchronized void save(List<ProxyRule> next) {
        synchronized (lock) {
            ensureLoaded();
            rules = new ArrayList<>();
            if (next != null) {
                for (ProxyRule rule : next) {
                    if (rule != null && rule.validate() == null) rules.add(rule.copy());
                }
            }
            persist();
        }
    }

    public synchronized void add(ProxyRule rule) {
        if (rule == null || rule.validate() != null) return;
        synchronized (lock) {
            ensureLoaded();
            List<ProxyRule> copy = listUnsafe();
            if (rule.id == null || rule.id.trim().isEmpty()) {
                rule.id = "rule-" + System.currentTimeMillis();
            }
            copy.add(rule.copy());
            rules = copy;
            persist();
        }
    }

    public synchronized void remove(String id) {
        synchronized (lock) {
            ensureLoaded();
            List<ProxyRule> copy = new ArrayList<>();
            for (ProxyRule rule : rules) {
                if (rule.id == null || !rule.id.equals(id)) copy.add(rule);
            }
            rules = copy;
            persist();
        }
    }

    public synchronized ProxyRule findForHost(String hostHeader) {
        synchronized (lock) {
            ensureLoaded();
            if (!enabled) return null;
            for (ProxyRule rule : rules) {
                if (rule.matchesHost(hostHeader)) return rule.copy();
            }
            return null;
        }
    }

    private List<ProxyRule> listUnsafe() {
        List<ProxyRule> copy = new ArrayList<>();
        for (ProxyRule rule : rules) copy.add(rule.copy());
        return copy;
    }

    private void ensureLoaded() {
        if (rules != null && !rules.isEmpty()) return;
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            enabled = root.optBoolean("enabled", false);
            JSONArray array = root.optJSONArray("rules");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    ProxyRule rule = ProxyRule.fromJson(array.optJSONObject(i));
                    if (rule.validate() == null) rules.add(rule);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read proxy rules", e);
            enabled = false;
            rules = new ArrayList<>();
        }
    }

    private boolean loaded;

    private void persist() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("enabled", enabled);
            JSONArray array = new JSONArray();
            for (ProxyRule rule : rules) array.put(rule.toJson());
            root.put("rules", array);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save proxy rules", e);
        }
    }
}
