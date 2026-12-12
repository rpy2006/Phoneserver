package com.yadaventerprise.phoneserver.data.transfer;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class UploadSessionStore {
    public static final class Session {
        public String id = "";
        public String projectId = "";
        public String folder = "";
        public String name = "";
        public String mimeType = "";
        public String description = "";
        public String tags = "";
        public String tempPath = "";
        public String targetPath = ""; // public relative path or destination hint
        public String expectedChecksum = ""; // optional sha256 of full file
        public long totalBytes = -1;
        public long receivedBytes = 0;
        public long createdAt;
        public long updatedAt;
        public String status = "active"; // active, completed, canceled, failed

        public JSONObject toJson() throws Exception {
            JSONObject j = new JSONObject();
            j.put("id", id); j.put("projectId", projectId); j.put("folder", folder); j.put("name", name);
            j.put("mimeType", mimeType); j.put("description", description); j.put("tags", tags);
            j.put("tempPath", tempPath); j.put("targetPath", targetPath); j.put("expectedChecksum", expectedChecksum);
            j.put("totalBytes", totalBytes); j.put("receivedBytes", receivedBytes);
            j.put("createdAt", createdAt); j.put("updatedAt", updatedAt); j.put("status", status);
            return j;
        }
        public static Session fromJson(JSONObject j) {
            Session s = new Session(); if (j == null) return s;
            s.id=j.optString("id",""); s.projectId=j.optString("projectId",""); s.folder=j.optString("folder","");
            s.name=j.optString("name",""); s.mimeType=j.optString("mimeType",""); s.description=j.optString("description","");
            s.tags=j.optString("tags",""); s.tempPath=j.optString("tempPath",""); s.targetPath=j.optString("targetPath",""); s.expectedChecksum=j.optString("expectedChecksum","");
            s.totalBytes=j.optLong("totalBytes",-1); s.receivedBytes=j.optLong("receivedBytes",0);
            s.createdAt=j.optLong("createdAt",0); s.updatedAt=j.optLong("updatedAt",0); s.status=j.optString("status","active");
            return s;
        }
    }

    private static volatile UploadSessionStore instance;
    private final File metaFile;
    private final File workDir;
    private final Object lock = new Object();

    private UploadSessionStore(File metaFile, File workDir) {
        this.metaFile = metaFile; this.workDir = workDir;
        StorageLayout.ensure(workDir); SecurityPaths.restrict(workDir);
    }

    public static UploadSessionStore get(Context context) {
        if (instance == null) {
            synchronized (UploadSessionStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
                    instance = new UploadSessionStore(new File(dir, "upload-sessions.json"), new File(dir, "upload-work"));
                }
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }
    public File workDir() { return workDir; }

    public Session create(Context context, String projectId, String folder, String name, String mimeType, long totalBytes, String description, String tags, String expectedChecksum) throws Exception {
        return create(context, projectId, folder, name, mimeType, totalBytes, description, tags, expectedChecksum, "");
    }

    public Session create(Context context, String projectId, String folder, String name, String mimeType, long totalBytes, String description, String tags, String expectedChecksum, String targetPath) throws Exception {
        synchronized (lock) {
            Session s = new Session();
            s.id = StorageLayout.generateId();
            s.projectId = projectId == null ? "" : projectId; s.folder = folder == null ? "" : folder; s.name = name;
            s.mimeType = mimeType == null ? "" : mimeType; s.totalBytes = totalBytes;
            s.description = description == null ? "" : description; s.tags = tags == null ? "" : tags;
            s.targetPath = targetPath == null ? "" : targetPath;
            s.expectedChecksum = expectedChecksum == null ? "" : expectedChecksum.trim().toLowerCase();
            s.createdAt = System.currentTimeMillis(); s.updatedAt = s.createdAt; s.status = "active";
            File part = new File(workDir, s.id + ".part");
            StorageLayout.ensure(workDir);
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) { if (totalBytes > 0) raf.setLength(totalBytes); }
            SecurityPaths.restrict(part);
            s.tempPath = part.getAbsolutePath();
            List<Session> all = readAll(); all.add(s); writeAll(all);
            return s;
        }
    }

    public Session get(String id) { synchronized (lock) { for (Session s : readAll()) if (id != null && id.equals(s.id)) return s; } return null; }

    public List<Session> list(String projectId) {
        synchronized (lock) {
            List<Session> out = new ArrayList<Session>();
            for (Session s : readAll()) if (projectId == null || projectId.equals(s.projectId)) out.add(s);
            Collections.sort(out, new Comparator<Session>() { @Override public int compare(Session a, Session b){ return Long.compare(b.updatedAt,a.updatedAt);} });
            return out;
        }
    }

    public Session append(String id, long offset, byte[] data, int len) throws Exception {
        synchronized (lock) {
            List<Session> all = readAll();
            Session found = null;
            for (Session s : all) if (id != null && id.equals(s.id)) { found = s; break; }
            if (found == null) throw new IllegalArgumentException("upload session not found");
            if (!"active".equals(found.status)) throw new IllegalStateException("upload session is not active");
            if (offset != found.receivedBytes) throw new IllegalArgumentException("offset mismatch: expected " + found.receivedBytes + " got " + offset);
            if (found.totalBytes >= 0 && found.receivedBytes + len > found.totalBytes) throw new IllegalArgumentException("chunk exceeds declared total size");
            File part = new File(found.tempPath);
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                raf.seek(offset);
                raf.write(data, 0, len);
            }
            found.receivedBytes += len;
            found.updatedAt = System.currentTimeMillis();
            writeAll(all);
            return found;
        }
    }

    public Session appendFromStream(String id, long offset, java.io.InputStream in, long length) throws Exception {
        synchronized (lock) {
            List<Session> all = readAll();
            Session found = null;
            for (Session s : all) if (id != null && id.equals(s.id)) { found = s; break; }
            if (found == null) throw new IllegalArgumentException("upload session not found");
            if (!"active".equals(found.status)) throw new IllegalStateException("upload session is not active");
            if (offset != found.receivedBytes) throw new IllegalArgumentException("offset mismatch: expected " + found.receivedBytes + " got " + offset);
            if (found.totalBytes >= 0 && length >= 0 && found.receivedBytes + length > found.totalBytes) throw new IllegalArgumentException("chunk exceeds declared total size");
            File part = new File(found.tempPath);
            long written = 0;
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                raf.seek(offset);
                byte[] buf = new byte[8192];
                while (length < 0 || written < length) {
                    int toRead = length < 0 ? buf.length : (int) Math.min(buf.length, length - written);
                    int n = in.read(buf, 0, toRead);
                    if (n == -1) break;
                    raf.write(buf, 0, n);
                    written += n;
                    if (found.totalBytes >= 0 && found.receivedBytes + written > found.totalBytes) throw new IllegalArgumentException("chunk exceeds declared total size");
                }
            }
            if (length >= 0 && written != length) throw new java.io.IOException("incomplete chunk body");
            found.receivedBytes += written;
            found.updatedAt = System.currentTimeMillis();
            writeAll(all);
            return found;
        }
    }

    public Session mark(String id, String status) {
        synchronized (lock) {
            List<Session> all = readAll();
            Session found = null;
            for (Session s : all) if (id != null && id.equals(s.id)) { found = s; s.status = status; s.updatedAt = System.currentTimeMillis(); break; }
            writeAll(all); return found;
        }
    }

    public void remove(String id) {
        synchronized (lock) {
            List<Session> all = readAll();
            for (int i = all.size()-1; i>=0; i--) {
                if (id != null && id.equals(all.get(i).id)) {
                    try { File p = new File(all.get(i).tempPath); if (p.exists()) p.delete(); } catch (Exception ignored) {}
                    all.remove(i);
                }
            }
            writeAll(all);
        }
    }

    private List<Session> readAll() {
        List<Session> out = new ArrayList<Session>();
        try { JSONArray arr = JsonStorage.readJsonArray(metaFile); for (int i=0;i<arr.length();i++){ JSONObject o=arr.optJSONObject(i); if(o!=null) out.add(Session.fromJson(o)); } } catch (Exception ignored) {}
        return out;
    }
    private void writeAll(List<Session> list) {
        try { JSONArray arr = new JSONArray(); for (Session s : list) arr.put(s.toJson()); JsonStorage.writeJsonArrayAtomic(metaFile, arr, true); SecurityPaths.restrict(metaFile); }
        catch (Exception e) { throw new RuntimeException("could not save upload sessions", e); }
    }
}
