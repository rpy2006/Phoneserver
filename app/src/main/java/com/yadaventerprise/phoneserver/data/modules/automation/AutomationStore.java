package com.yadaventerprise.phoneserver.data.modules.automation;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private configuration, rules and bounded run history. */
public final class AutomationStore {

    private static volatile AutomationStore instance;
    private final File configFile;
    private final File rulesFile;
    private final File historyFile;
    private final Object configLock = new Object();
    private final Object rulesLock = new Object();
    private final Object historyLock = new Object();

    private AutomationStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "automation-config.json");
        this.rulesFile = new File(dir, "automation-rules.json");
        this.historyFile = new File(dir, "automation-history.json");
    }

    public static AutomationStore get(Context context) {
        if (instance == null) {
            synchronized (AutomationStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new AutomationStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public AutomationConfig getConfig() {
        synchronized (configLock) {
            try {
                return AutomationConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new AutomationConfig();
            }
        }
    }

    public void saveConfig(AutomationConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<AutomationRule> rules() {
        synchronized (rulesLock) {
            List<AutomationRule> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(rulesFile);
                for (int i = 0; i < arr.length(); i++) {
                    AutomationRule rule = AutomationRule.fromJson(arr.optJSONObject(i));
                    if (rule != null) out.add(rule);
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public AutomationRule getRule(String id) {
        if (id == null) return null;
        synchronized (rulesLock) {
            for (AutomationRule rule : rules()) {
                if (rule.id.equals(id)) return rule;
            }
            return null;
        }
    }

    /** Saves or updates a rule, returning false when the rule cap is reached. */
    public boolean saveRule(AutomationRule rule) throws Exception {
        if (rule == null || rule.id.isEmpty()) return false;
        synchronized (rulesLock) {
            List<AutomationRule> all = rules();
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(rule.id)) {
                    all.set(i, AutomationRule.copy(rule));
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (all.size() >= AutomationConfig.MAX_RULES) return false;
                all.add(AutomationRule.copy(rule));
            }
            JSONArray arr = new JSONArray();
            for (AutomationRule item : all) arr.put(item.toJson());
            JsonStorage.writeJsonArrayAtomic(rulesFile, arr, true);
            SecurityPaths.restrict(rulesFile);
            return true;
        }
    }

    public void deleteRule(String id) throws Exception {
        if (id == null) return;
        synchronized (rulesLock) {
            List<AutomationRule> all = rules();
            JSONArray arr = new JSONArray();
            boolean changed = false;
            for (AutomationRule rule : all) {
                if (rule.id.equals(id)) {
                    changed = true;
                } else {
                    arr.put(rule.toJson());
                }
            }
            if (changed) {
                JsonStorage.writeJsonArrayAtomic(rulesFile, arr, true);
                SecurityPaths.restrict(rulesFile);
            }
        }
    }

    public List<AutomationRunEntry> history(int limit) {
        int max = Math.max(1, Math.min(500, limit));
        synchronized (historyLock) {
            List<AutomationRunEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(historyFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    AutomationRunEntry entry = AutomationRunEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) out.add(entry);
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> Long.compare(b.time, a.time));
            return out;
        }
    }

    public void append(AutomationRunEntry entry, int maxHistory) throws Exception {
        if (entry == null) return;
        int cap = Math.max(AutomationConfig.MIN_HISTORY,
                Math.min(AutomationConfig.MAX_HISTORY, maxHistory));
        synchronized (historyLock) {
            JSONArray arr = JsonStorage.readJsonArray(historyFile);
            arr.put(entry.toJson());
            if (arr.length() > cap) {
                JSONArray trimmed = new JSONArray();
                for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                arr = trimmed;
            }
            JsonStorage.writeJsonArrayAtomic(historyFile, arr, true);
            SecurityPaths.restrict(historyFile);
        }
    }

    public void clearHistory() throws Exception {
        synchronized (historyLock) {
            JsonStorage.writeJsonArrayAtomic(historyFile, new JSONArray(), true);
            SecurityPaths.restrict(historyFile);
        }
    }
}
