package com.yadaventerprise.phoneserver.data.modules.status;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private config, uptime samples and incidents for Status Page. */
public final class StatusPageStore {

    private static volatile StatusPageStore instance;
    private final File configFile;
    private final File samplesFile;
    private final File incidentsFile;
    private final Object lock = new Object();

    private StatusPageStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "status-page-config.json");
        this.samplesFile = new File(dir, "status-page-samples.json");
        this.incidentsFile = new File(dir, "status-page-incidents.json");
    }

    public static StatusPageStore get(Context context) {
        if (instance == null) {
            synchronized (StatusPageStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new StatusPageStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public StatusPageConfig getConfig() {
        synchronized (lock) {
            try {
                return StatusPageConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new StatusPageConfig();
            }
        }
    }

    public void saveConfig(StatusPageConfig config) throws Exception {
        if (config == null) return;
        synchronized (lock) {
            try {
                JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
                SecurityPaths.restrict(configFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not save status page config", e);
            }
        }
    }

    public List<StatusSample> samples(int limit) {
        int max = Math.max(1, Math.min(StatusPageConfig.MAX_SAMPLES, limit));
        synchronized (lock) {
            List<StatusSample> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(samplesFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    StatusSample sample = StatusSample.fromJson(arr.optJSONObject(i));
                    if (sample != null) out.add(sample);
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    /** Records a sample, throttled to the configured interval to bound growth. */
    public boolean recordSample(StatusSample sample, long now) throws Exception {
        if (sample == null) return false;
        synchronized (lock) {
            StatusPageConfig config = getConfig();
            try {
                JSONArray arr = JsonStorage.readJsonArray(samplesFile);
                if (arr.length() > 0) {
                    JSONObject last = arr.optJSONObject(arr.length() - 1);
                    if (last != null && now - last.optLong("time", 0) < config.sampleIntervalSeconds * 1000L) {
                        return false;
                    }
                }
                arr.put(sample.toJson());
                int cap = config.maxSamples;
                if (arr.length() > cap) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(samplesFile, arr, true);
                SecurityPaths.restrict(samplesFile);
                return true;
            } catch (Exception e) {
                throw new IllegalStateException("could not save status sample", e);
            }
        }
    }

    public List<StatusIncident> incidents(int limit) {
        int max = Math.max(1, Math.min(StatusPageConfig.MAX_INCIDENTS, limit));
        synchronized (lock) {
            List<StatusIncident> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(incidentsFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    StatusIncident incident = StatusIncident.fromJson(arr.optJSONObject(i));
                    if (incident != null) out.add(incident);
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
            return out;
        }
    }

    public StatusIncident addIncident(StatusIncident incident) throws Exception {
        if (incident == null || incident.title.isEmpty()) return null;
        synchronized (lock) {
            try {
                StatusPageConfig config = getConfig();
                JSONArray arr = JsonStorage.readJsonArray(incidentsFile);
                arr.put(incident.toJson());
                int cap = config.maxIncidents;
                if (arr.length() > cap) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(incidentsFile, arr, true);
                SecurityPaths.restrict(incidentsFile);
                return incident;
            } catch (Exception e) {
                throw new IllegalStateException("could not save status incident", e);
            }
        }
    }

    /** Resolves an open incident by id; returns the updated copy or null. */
    public StatusIncident resolveIncident(String id, long now) throws Exception {
        if (id == null || id.isEmpty()) return null;
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(incidentsFile);
                StatusIncident updated = null;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null || !id.equals(o.optString("id", ""))) continue;
                    StatusIncident incident = StatusIncident.fromJson(o);
                    if (incident != null && incident.isOpen()) {
                        incident.resolvedAt = now;
                        arr.put(i, incident.toJson());
                        updated = incident;
                    }
                    break;
                }
                if (updated != null) {
                    JsonStorage.writeJsonArrayAtomic(incidentsFile, arr, true);
                    SecurityPaths.restrict(incidentsFile);
                }
                return updated;
            } catch (Exception e) {
                throw new IllegalStateException("could not resolve status incident", e);
            }
        }
    }

    public void clearHistory() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(samplesFile, new JSONArray(), true);
                SecurityPaths.restrict(samplesFile);
            } catch (Exception e) {
                throw new IllegalStateException("could not clear status history", e);
            }
        }
    }
}
