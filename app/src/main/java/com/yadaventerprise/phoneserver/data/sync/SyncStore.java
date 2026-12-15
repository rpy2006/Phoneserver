package com.yadaventerprise.phoneserver.data.sync;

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

/** App-private JSON storage for sync configs and run summaries. */
public final class SyncStore {
    private static volatile SyncStore instance;
    private final File configFile;
    private final File runsFile;
    private final File logsDir;
    private final Object lock = new Object();

    private SyncStore(File configFile, File runsFile, File logsDir) {
        this.configFile = configFile; this.runsFile = runsFile; this.logsDir = logsDir;
        StorageLayout.ensure(logsDir); SecurityPaths.restrict(logsDir);
    }

    public static SyncStore get(Context context) {
        if (instance == null) {
            synchronized (SyncStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
                    instance = new SyncStore(new File(dir, "sync-configs.json"), new File(dir, "sync-runs.json"), new File(dir, "sync-logs"));
                }
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }

    public List<SyncConfig> configs() {
        synchronized (lock) {
            List<SyncConfig> out = new ArrayList<SyncConfig>();
            try { JSONArray arr = JsonStorage.readJsonArray(configFile); for (int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null) out.add(SyncConfig.fromJson(o)); } } catch (Exception ignored) {}
            Collections.sort(out, new Comparator<SyncConfig>() { @Override public int compare(SyncConfig a, SyncConfig b){ return Long.compare(b.updatedAt,a.updatedAt);} });
            return out;
        }
    }
    public SyncConfig config(String id) { synchronized (lock) { for (SyncConfig c: readConfigs()) if (id!=null && id.equals(c.id)) return c; } return null; }
    public void upsert(SyncConfig c) {
        synchronized (lock) {
            List<SyncConfig> all = readConfigs(); boolean found=false;
            for (int i=0;i<all.size();i++) if (all.get(i).id!=null && all.get(i).id.equals(c.id)) { all.set(i,c); found=true; break; }
            if (!found) all.add(c); writeConfigs(all);
        }
    }
    public void removeConfig(String id) { synchronized (lock) { List<SyncConfig> all=readConfigs(); for(int i=all.size()-1;i>=0;i--) if(id!=null&&id.equals(all.get(i).id)) all.remove(i); writeConfigs(all);} }

    /** Deletes a config together with its local run summaries and per-run logs. */
    public void deleteConfigData(String id) {
        if (id == null || id.trim().isEmpty()) return;
        synchronized (lock) {
            List<SyncRun> runs = readRuns();
            for (SyncRun run : runs) {
                if (id.equals(run.configId)) {
                    File log = logFile(run.id);
                    if (log.exists() && !log.delete()) {
                        log.deleteOnExit();
                    }
                }
            }
            List<SyncRun> kept = new ArrayList<SyncRun>();
            for (SyncRun run : runs) if (!id.equals(run.configId)) kept.add(run);
            writeRuns(kept);

            List<SyncConfig> configs = readConfigs();
            for (int i = configs.size() - 1; i >= 0; i--) {
                if (id.equals(configs.get(i).id)) configs.remove(i);
            }
            writeConfigs(configs);
        }
    }

    public List<SyncRun> runs(String configId) {
        synchronized (lock) {
            List<SyncRun> out = new ArrayList<SyncRun>();
            try { JSONArray arr = JsonStorage.readJsonArray(runsFile); for(int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null){ SyncRun r=SyncRun.fromJson(o); if(configId==null||configId.equals(r.configId)) out.add(r);} } } catch (Exception ignored) {}
            Collections.sort(out, new Comparator<SyncRun>() { @Override public int compare(SyncRun a, SyncRun b){ return Long.compare(b.startedAt,a.startedAt);} });
            if (out.size()>100) out = new ArrayList<SyncRun>(out.subList(0,100));
            return out;
        }
    }
    public SyncRun run(String runId) { synchronized (lock) { for (SyncRun r : readRuns()) if (runId!=null&&runId.equals(r.id)) return r; } return null; }
    public void upsertRun(SyncRun run) {
        synchronized (lock) {
            List<SyncRun> all=readRuns(); boolean found=false;
            for(int i=0;i<all.size();i++) if(all.get(i).id!=null&&all.get(i).id.equals(run.id)){ all.set(i,run); found=true; break; }
            if(!found) all.add(run);
            Collections.sort(all, new Comparator<SyncRun>() { @Override public int compare(SyncRun a, SyncRun b){ return Long.compare(b.startedAt,a.startedAt);} });
            if (all.size()>200) all = new ArrayList<SyncRun>(all.subList(0,200));
            writeRuns(all);
        }
    }

    public void appendLog(String runId, SyncLogEntry entry) {
        synchronized (lock) {
            try {
                File f = logFile(runId);
                JSONArray arr = JsonStorage.readJsonArray(f);
                arr.put(entry.toJson());
                // keep bounded per run
                if (arr.length() > 500) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length()-500; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(f, arr, true); SecurityPaths.restrict(f);
            } catch (Exception ignored) {}
        }
    }
    public List<SyncLogEntry> logs(String runId) {
        synchronized (lock) {
            List<SyncLogEntry> out = new ArrayList<SyncLogEntry>();
            try { JSONArray arr = JsonStorage.readJsonArray(logFile(runId)); for(int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null) out.add(SyncLogEntry.fromJson(o)); } } catch (Exception ignored) {}
            return out;
        }
    }

    private File logFile(String runId) { String safe = runId==null?"unknown":runId.replaceAll("[^A-Za-z0-9_-]","_"); return new File(logsDir, safe+".json"); }
    private List<SyncConfig> readConfigs(){ List<SyncConfig> out=new ArrayList<SyncConfig>(); try{ JSONArray arr=JsonStorage.readJsonArray(configFile); for(int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null) out.add(SyncConfig.fromJson(o)); } }catch(Exception ignored){} return out; }
    private void writeConfigs(List<SyncConfig> list){ try{ JSONArray arr=new JSONArray(); for(SyncConfig c:list) arr.put(c.toJson()); JsonStorage.writeJsonArrayAtomic(configFile,arr,true); SecurityPaths.restrict(configFile);}catch(Exception e){ throw new RuntimeException("could not save sync configs",e);} }
    private List<SyncRun> readRuns(){ List<SyncRun> out=new ArrayList<SyncRun>(); try{ JSONArray arr=JsonStorage.readJsonArray(runsFile); for(int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null) out.add(SyncRun.fromJson(o)); } }catch(Exception ignored){} return out; }
    private void writeRuns(List<SyncRun> list){ try{ JSONArray arr=new JSONArray(); for(SyncRun r:list) arr.put(r.toJson()); JsonStorage.writeJsonArrayAtomic(runsFile,arr,true); SecurityPaths.restrict(runsFile);}catch(Exception e){ throw new RuntimeException("could not save sync runs",e);} }
}
