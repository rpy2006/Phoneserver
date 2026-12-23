package com.yadaventerprise.phoneserver.data.modules.vault;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private vault config, entries and redacted audit log. */
public final class VaultStore {

    private static volatile VaultStore instance;
    private final File configFile;
    private final File entriesFile;
    private final File auditFile;
    private final Object configLock = new Object();
    private final Object entriesLock = new Object();
    private final Object auditLock = new Object();

    private VaultStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        configFile = new File(dir, "vault-config.json");
        entriesFile = new File(dir, "vault-entries.json");
        auditFile = new File(dir, "vault-audit.json");
    }

    public static VaultStore get(Context context) {
        if (instance == null) {
            synchronized (VaultStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new VaultStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public VaultConfig getConfig() {
        synchronized (configLock) {
            try {
                return VaultConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new VaultConfig();
            }
        }
    }

    public void saveConfig(VaultConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<VaultEntry> entries() {
        synchronized (entriesLock) {
            List<VaultEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(entriesFile);
                for (int i = 0; i < arr.length(); i++) {
                    VaultEntry entry = VaultEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) out.add(entry);
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> {
                if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                return a.title.compareToIgnoreCase(b.title);
            });
            return out;
        }
    }

    public VaultEntry find(String id) {
        if (!VaultPolicy.validId(id)) return null;
        synchronized (entriesLock) {
            for (VaultEntry entry : entries()) if (entry.id.equals(id)) return entry;
            return null;
        }
    }

    public boolean save(VaultEntry entry, int maxEntries) throws Exception {
        if (entry == null || !VaultPolicy.validId(entry.id)) return false;
        synchronized (entriesLock) {
            List<VaultEntry> entries = entries();
            boolean exists = false;
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).id.equals(entry.id)) {
                    entries.set(i, entry);
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                if (entries.size() >= Math.max(VaultConfig.MIN_ENTRIES,
                        Math.min(VaultConfig.MAX_ENTRIES, maxEntries))) return false;
                entries.add(entry);
            }
            writeEntries(entries);
            return true;
        }
    }

    public boolean delete(String id) throws Exception {
        if (!VaultPolicy.validId(id)) return false;
        synchronized (entriesLock) {
            List<VaultEntry> entries = entries();
            boolean removed = entries.removeIf(entry -> entry.id.equals(id));
            if (removed) writeEntries(entries);
            return removed;
        }
    }

    private void writeEntries(List<VaultEntry> entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (VaultEntry entry : entries) arr.put(entry.toStoredJson());
        JsonStorage.writeJsonArrayAtomic(entriesFile, arr, true);
        SecurityPaths.restrict(entriesFile);
    }

    public List<VaultAuditEntry> audit() {
        synchronized (auditLock) {
            List<VaultAuditEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(auditFile);
                for (int i = 0; i < arr.length(); i++) {
                    VaultAuditEntry entry = VaultAuditEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) out.add(entry);
                }
            } catch (Exception ignored) {
            }
            out.sort(Comparator.comparingLong((VaultAuditEntry e) -> e.time).reversed());
            return out;
        }
    }

    public void appendAudit(VaultAuditEntry entry, int maxAudit) throws Exception {
        if (entry == null) return;
        synchronized (auditLock) {
            List<VaultAuditEntry> entries = audit();
            entries.add(entry);
            int cap = Math.max(VaultConfig.MIN_AUDIT,
                    Math.min(VaultConfig.MAX_AUDIT, maxAudit));
            while (entries.size() > cap) entries.remove(0);
            writeAudit(entries);
        }
    }

    public void clearAudit() throws Exception {
        synchronized (auditLock) {
            writeAudit(Collections.emptyList());
        }
    }

    private void writeAudit(List<VaultAuditEntry> entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (VaultAuditEntry entry : entries) arr.put(entry.toJson());
        JsonStorage.writeJsonArrayAtomic(auditFile, arr, true);
        SecurityPaths.restrict(auditFile);
    }
}
