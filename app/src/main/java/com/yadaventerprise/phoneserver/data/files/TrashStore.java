package com.yadaventerprise.phoneserver.data.files;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.network.http.DataException;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** JSON-backed recycle bin for public files. Project-file trash is handled separately. */
public final class TrashStore {
    private static volatile TrashStore instance;
    private final File metaFile;
    private final File trashDir;
    private final Object lock = new Object();

    private TrashStore(File metaFile, File trashDir) {
        this.metaFile = metaFile;
        this.trashDir = trashDir;
        StorageLayout.ensure(trashDir);
    }

    public static TrashStore get(Context context) {
        if (instance == null) {
            synchronized (TrashStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir);
                    SecurityPaths.restrict(dir);
                    instance = new TrashStore(new File(dir, "recycle-bin.json"), new File(dir, "trash"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public List<TrashEntry> list() {
        synchronized (lock) {
            List<TrashEntry> out = readAll();
            Collections.sort(out, new Comparator<TrashEntry>() {
                @Override public int compare(TrashEntry a, TrashEntry b) { return Long.compare(b.deletedAt, a.deletedAt); }
            });
            return out;
        }
    }

    public TrashEntry movePublicPathToTrash(Context context, String relativePath) throws DataException {
        File target = ContentStore.resolveSafePath(context, relativePath);
        if (target == null || !target.exists()) throw DataException.notFound("file");
        String safeRel = relativePath == null ? "" : relativePath.replaceAll("^/+", "");
        if (safeRel.isEmpty()) throw new DataException("invalid path", 400);
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            TrashEntry e = new TrashEntry();
            e.id = StorageLayout.generateId();
            e.source = TrashEntry.SOURCE_PUBLIC;
            e.originalPath = safeRel;
            e.originalName = target.getName();
            e.sizeBytes = target.isFile() ? target.length() : folderSize(target);
            e.mimeType = target.isDirectory() ? "inode/directory" : guessMime(target.getName());
            e.deletedAt = System.currentTimeMillis();
            e.trashFileName = e.id + "_" + PathGuard.sanitizeFileName(target.getName());
            File dest = new File(trashDir, e.trashFileName);
            StorageLayout.ensure(trashDir);
            if (!target.renameTo(dest)) {
                if (target.isDirectory()) copyDir(target, dest); else copyFile(target, dest);
                if (!deleteRecursive(target)) {
                    deleteRecursive(dest);
                    throw new DataException("could not move item to recycle bin", 500);
                }
            }
            e.checksum = target.isDirectory() ? "" : sha256(dest);
            all.add(e);
            writeAll(all);
            return e;
        }
    }

    public void restorePublicFile(Context context, String id) throws DataException {
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            TrashEntry found = null;
            for (TrashEntry e : all) { if (id != null && id.equals(e.id)) { found = e; break; } }
            if (found == null) throw DataException.notFound("recycle bin item");
            File src = new File(trashDir, found.trashFileName);
            if (!src.exists()) throw new DataException("recycle bin content is missing", 410);
            File dest = ContentStore.resolveSafePath(context, found.originalPath);
            if (dest == null) throw new DataException("invalid original path", 400);
            File parent = dest.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (dest.exists()) {
                dest = uniqueName(dest);
            }
            if (!src.renameTo(dest)) {
                if (src.isDirectory()) copyDir(src, dest); else copyFile(src, dest);
                if (!deleteRecursive(src)) throw new DataException("could not restore item", 500);
            }
            removeById(all, id);
            writeAll(all);
        }
    }

    public void deletePermanently(String id) throws DataException {
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            TrashEntry found = null;
            for (TrashEntry e : all) { if (id != null && id.equals(e.id)) { found = e; break; } }
            if (found == null) throw DataException.notFound("recycle bin item");
            File f = new File(trashDir, found.trashFileName);
            if (f.exists() && !deleteRecursive(f)) throw new DataException("could not delete recycle bin item", 500);
            removeById(all, id);
            writeAll(all);
        }
    }

    public void empty() {
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            for (TrashEntry e : all) {
                File f = new File(trashDir, e.trashFileName);
                if (f.exists()) deleteRecursive(f);
            }
            writeAll(new ArrayList<TrashEntry>());
        }
    }

    public File contentFile(String id) throws DataException {
        synchronized (lock) {
            for (TrashEntry e : readAll()) {
                if (id != null && id.equals(e.id)) {
                    File f = new File(trashDir, e.trashFileName);
                    if (!f.exists()) throw new DataException("recycle bin content is missing", 410);
                    return f;
                }
            }
        }
        throw DataException.notFound("recycle bin item");
    }

    private List<TrashEntry> readAll() {
        List<TrashEntry> out = new ArrayList<TrashEntry>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(metaFile);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(TrashEntry.fromJson(o));
            }
        } catch (Exception e) {
            Log.w("TrashStore", "read failed", e);
        }
        return out;
    }

    private void writeAll(List<TrashEntry> entries) {
        try {
            JSONArray arr = new JSONArray();
            for (TrashEntry e : entries) arr.put(e.toJson());
            JsonStorage.writeJsonArrayAtomic(metaFile, arr, true);
            SecurityPaths.restrict(metaFile);
        } catch (Exception e) {
            throw new RuntimeException("could not save recycle bin metadata", e);
        }
    }

    private static void removeById(List<TrashEntry> list, String id) {
        for (int i = list.size() - 1; i >= 0; i--) {
            if (id != null && id.equals(list.get(i).id)) list.remove(i);
        }
    }

    private static File uniqueName(File dest) {
        String name = dest.getName();
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        File parent = dest.getParentFile();
        for (int i = 1; i < 10000; i++) {
            File c = new File(parent, base + " (restored " + i + ")" + ext);
            if (!c.exists()) return c;
        }
        return new File(parent, base + " (restored " + System.currentTimeMillis() + ")" + ext);
    }

    private static void copyFile(File src, File dst) throws DataException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            out.flush();
        } catch (IOException e) {
            if (dst.exists()) dst.delete();
            throw new DataException("file copy failed", 500);
        }
    }

    private static void copyDir(File src, File dst) throws DataException {
        if (!dst.exists() && !dst.mkdirs()) throw new DataException("could not create directory", 500);
        File[] children = src.listFiles();
        if (children == null) return;
        for (File child : children) {
            File next = new File(dst, child.getName());
            if (child.isDirectory()) copyDir(child, next);
            else copyFile(child, next);
        }
    }

    private static boolean deleteRecursive(File file) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursive(child)) return false;
                }
            }
        }
        return file.delete();
    }

    private static long folderSize(File dir) {
        long total = 0;
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            if (child.isDirectory()) total += folderSize(child);
            else total += child.length();
        }
        return total;
    }

    private static String sha256(File file) {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) md.update(buf, 0, r);
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) { sb.append(Character.forDigit((b >> 4) & 0xF, 16)); sb.append(Character.forDigit(b & 0xF, 16)); }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String guessMime(String name) {
        String lower = name == null ? "" : name.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }
}
