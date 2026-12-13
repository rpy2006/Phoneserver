package com.yadaventerprise.phoneserver.data.files;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.ContentStoreBridge;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.network.http.DataException;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class FileVersionStore {
    /** Oldest versions beyond this count (per file) are pruned automatically. */
    public static final int MAX_VERSIONS_PER_FILE = 20;
    private static volatile FileVersionStore instance;
    private final File metaFile;
    private final File versionsDir;
    private final Object lock = new Object();

    private FileVersionStore(File metaFile, File versionsDir) {
        this.metaFile = metaFile; this.versionsDir = versionsDir; StorageLayout.ensure(versionsDir);
    }

    public static FileVersionStore get(Context context) {
        if (instance == null) {
            synchronized (FileVersionStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
                    instance = new FileVersionStore(new File(dir, "file-versions.json"), new File(dir, "versions"));
                }
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }

    public List<FileVersion> listProjectVersions(String projectId, String fileId) {
        synchronized (lock) {
            List<FileVersion> out = new ArrayList<FileVersion>();
            for (FileVersion v : readAll()) {
                if ("project".equals(v.source) && eq(projectId, v.projectId) && eq(fileId, v.fileId)) out.add(v);
            }
            Collections.sort(out, new Comparator<FileVersion>() { @Override public int compare(FileVersion a, FileVersion b) { return Long.compare(b.createdAt, a.createdAt); }});
            return out;
        }
    }

    public FileVersion snapshotProjectFile(Context context, Records.FileRecord record, String reason) throws DataException {
        File src = ContentStoreBridge.layout(context).contentFile(record.projectId, record.storageKey);
        if (!src.exists()) throw new DataException("stored file content is missing on disk", 410);
        synchronized (lock) {
            FileVersion v = new FileVersion();
            v.id = StorageLayout.generateId();
            v.source = "project"; v.projectId = record.projectId; v.fileId = record.id;
            v.originalName = record.originalName; v.folderPath = record.folderPath;
            v.mimeType = record.mimeType; v.sizeBytes = record.sizeBytes; v.checksum = record.checksum;
            v.createdAt = System.currentTimeMillis(); v.reason = reason == null ? "update" : reason;
            v.storageName = v.id + "_" + PathGuard.sanitizeFileName(record.originalName);
            File dest = new File(versionsDir, v.storageName);
            copy(src, dest);
            List<FileVersion> all = readAll(); all.add(v);
            prune(all, "project", record.projectId, record.id);
            writeAll(all);
            return v;
        }
    }

    public FileVersion get(String versionId) throws DataException {
        synchronized (lock) {
            for (FileVersion v : readAll()) if (eq(versionId, v.id)) return v;
        }
        throw DataException.notFound("file version");
    }

    public File contentFile(String versionId) throws DataException {
        FileVersion v = get(versionId);
        File f = new File(versionsDir, v.storageName);
        if (!f.exists()) throw new DataException("version content is missing", 410);
        return f;
    }

    public void deleteVersion(String versionId) throws DataException {
        synchronized (lock) {
            List<FileVersion> all = readAll();
            FileVersion found = null;
            for (FileVersion v : all) if (eq(versionId, v.id)) { found = v; break; }
            if (found == null) throw DataException.notFound("file version");
            File f = new File(versionsDir, found.storageName);
            if (f.exists() && !f.delete()) throw new DataException("could not delete version file", 500);
            for (int i = all.size()-1; i>=0; i--) if (eq(versionId, all.get(i).id)) all.remove(i);
            writeAll(all);
        }
    }

    public List<FileVersion> listPublicVersions(String relativePath) {
        synchronized (lock) {
            List<FileVersion> out = new ArrayList<FileVersion>();
            String key = normalizeKey(relativePath);
            if (key.isEmpty()) return out;
            for (FileVersion v : readAll()) {
                if ("public".equals(v.source) && key.equals(normalizeKey(v.fileId))) out.add(v);
            }
            Collections.sort(out, new Comparator<FileVersion>() { @Override public int compare(FileVersion a, FileVersion b) { return Long.compare(b.createdAt, a.createdAt); }});
            return out;
        }
    }

    public FileVersion snapshotPublicFile(Context context, File src, String relativePath, String reason) throws DataException {
        if (src == null || !src.exists() || !src.isFile()) throw DataException.notFound("file");
        String key = PathGuard.normalizeRelative(relativePath);
        if (key == null || key.isEmpty()) throw new DataException("invalid path", 400);
        synchronized (lock) {
            FileVersion v = new FileVersion();
            v.id = StorageLayout.generateId();
            v.source = "public";
            v.projectId = "";
            v.fileId = key;
            v.originalName = src.getName();
            v.folderPath = key.contains("/") ? key.substring(0, key.lastIndexOf('/')) : "";
            v.mimeType = guessMime(src.getName());
            v.sizeBytes = src.length();
            v.checksum = sha256(src);
            v.createdAt = System.currentTimeMillis();
            v.reason = reason == null ? "update" : reason;
            v.storageName = v.id + "_" + PathGuard.sanitizeFileName(src.getName());
            File dest = new File(versionsDir, v.storageName);
            copy(src, dest);
            List<FileVersion> all = readAll(); all.add(v);
            prune(all, "public", "", key);
            writeAll(all);
            return v;
        }
    }

    public void restorePublicVersion(Context context, String versionId) throws DataException {
        FileVersion v = get(versionId);
        if (!"public".equals(v.source)) throw new DataException("unsupported version source", 400);
        File target = com.yadaventerprise.phoneserver.data.storage.ContentStore.resolveSafePath(context, v.fileId);
        if (target == null) throw new DataException("invalid original path", 400);
        File parent = target.getParentFile(); if (parent != null && !parent.exists()) parent.mkdirs();
        if (target.exists() && target.isFile()) {
            // preserve current as version before restoring
            snapshotPublicFile(context, target, v.fileId, "before-restore");
        }
        File src = contentFile(versionId);
        copy(src, target);
        com.yadaventerprise.phoneserver.data.storage.ContentStore.scanFile(context, target);
    }

    private static String sha256(File file) {
        try (InputStream in = new FileInputStream(file)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192]; int r; while ((r=in.read(buf))!=-1) md.update(buf,0,r);
            byte[] digest = md.digest(); StringBuilder sb = new StringBuilder();
            for (byte b : digest) { sb.append(Character.forDigit((b>>4)&0xF,16)); sb.append(Character.forDigit(b&0xF,16)); }
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
    private static String guessMime(String name) {
        String lower = name == null ? "" : name.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    public void restoreProjectVersion(Context context, String versionId) throws DataException {
        FileVersion v = get(versionId);
        if (!"project".equals(v.source)) throw new DataException("unsupported version source", 400);
        Records.FileRecord current = com.yadaventerprise.phoneserver.data.storage.FileStore.require(context, v.projectId, v.fileId);
        // snapshot current before restore
        snapshotProjectFile(context, current, "before-restore");
        File src = contentFile(versionId);
        File dest = ContentStoreBridge.layout(context).contentFile(current.projectId, current.storageKey);
        copy(src, dest);
        // update metadata
        android.database.sqlite.SQLiteDatabase db = com.yadaventerprise.phoneserver.data.database.SystemDatabase.get(context).getWritableDatabase();
        android.content.ContentValues values = new android.content.ContentValues();
        values.put("size_bytes", dest.length());
        values.put("checksum", v.checksum);
        values.put("mime_type", v.mimeType == null ? current.mimeType : v.mimeType);
        values.put("updated_at", System.currentTimeMillis());
        db.update("files", values, "id=?", new String[]{current.id});
        ProjectStore.logOperation(context, v.projectId, "file.version.restore", current.originalName);
    }

    /** Normalizes a public-file key so the same file always maps to one version list. */
    public static String normalizeKey(String path) {
        String normalized = PathGuard.normalizeRelative(path);
        if (normalized != null) return normalized;
        if (path == null) return "";
        return path.trim().replace('\\', '/').replaceAll("^/+", "");
    }

    /**
     * Keeps only the newest {@link #MAX_VERSIONS_PER_FILE} versions for one target.
     * Old version content is removed from disk; if a content file cannot be
     * deleted its metadata is kept so nothing is silently lost.
     */
    private void prune(List<FileVersion> all, String source, String projectId, String fileId) {
        List<FileVersion> matching = new ArrayList<FileVersion>();
        for (FileVersion v : all) {
            if (eq(source, v.source) && eq(projectId, v.projectId) && eq(fileId, normalizeKey(v.fileId))) {
                matching.add(v);
            }
        }
        if (matching.size() <= MAX_VERSIONS_PER_FILE) return;
        Collections.sort(matching, new Comparator<FileVersion>() {
            @Override public int compare(FileVersion a, FileVersion b) { return Long.compare(b.createdAt, a.createdAt); }
        });
        for (int i = MAX_VERSIONS_PER_FILE; i < matching.size(); i++) {
            FileVersion old = matching.get(i);
            File content = new File(versionsDir, old.storageName);
            if (content.exists() && !content.delete()) continue;
            all.remove(old);
        }
    }

    private List<FileVersion> readAll() {
        List<FileVersion> out = new ArrayList<FileVersion>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(metaFile);
            for (int i=0;i<arr.length();i++){ JSONObject o = arr.optJSONObject(i); if (o!=null) out.add(FileVersion.fromJson(o)); }
        } catch (Exception ignored) {}
        return out;
    }
    private void writeAll(List<FileVersion> list) {
        try {
            JSONArray arr = new JSONArray(); for (FileVersion v : list) arr.put(v.toJson());
            JsonStorage.writeJsonArrayAtomic(metaFile, arr, true); SecurityPaths.restrict(metaFile);
        } catch (Exception e) { throw new RuntimeException("could not save file versions", e); }
    }
    private static void copy(File src, File dst) throws DataException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192]; int r; while ((r=in.read(buf))!=-1) out.write(buf,0,r); out.flush();
        } catch (Exception e) { if (dst.exists()) dst.delete(); throw new DataException("could not copy version content", 500); }
    }
    private static boolean eq(String a, String b){ return a==null?b==null:a.equals(b); }
}
