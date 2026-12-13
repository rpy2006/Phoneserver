package com.yadaventerprise.phoneserver.data.files;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.network.http.DataException;
import com.yadaventerprise.phoneserver.security.PathGuard;
import com.yadaventerprise.phoneserver.data.storage.ContentStoreBridge;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.database.SystemDatabase;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;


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
                try {
                    if (target.isDirectory()) copyDir(target, dest); else copyFile(target, dest);
                } catch (DataException failure) {
                    deleteRecursive(dest);
                    throw failure;
                }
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

    public TrashEntry moveProjectFileToTrash(Context context, String projectId, String fileId) throws DataException {
        Records.FileRecord record = FileStore.require(context, projectId, fileId);
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            TrashEntry e = trashProjectContent(context, record);
            SystemDatabase.get(context).getWritableDatabase().delete("files", "id=?", new String[]{record.id});
            ProjectStore.logOperation(context, projectId, "file.trash", record.originalName);
            all.add(e);
            writeAll(all);
            return e;
        }
    }

    /** Summary of a recursive project-folder move into the recycle bin. */
    public static class FolderMoveResult {
        public int filesMoved;
        public int foldersDeleted;
        public long bytesMoved;
    }

    /**
     * Moves every file inside a project folder (and its subfolders) into the recycle bin
     * and removes the folder records. This is the recycle-safe path used by the API and
     * the Project Files UI; nothing is hard-deleted unless a permanent delete is asked for.
     */
    public FolderMoveResult moveProjectFolderToTrash(Context context, String projectId, String folderPath)
            throws DataException {
        ProjectStore.require(context, projectId);
        String folder = PathGuard.normalizeRelative(folderPath);
        if (folder == null || folder.isEmpty()) throw new DataException("invalid folder path", 400);

        synchronized (lock) {
            SQLiteDatabase db = SystemDatabase.get(context).getWritableDatabase();
            List<String> folderPaths = new ArrayList<>();
            try (android.database.Cursor c = db.rawQuery("SELECT path FROM folders WHERE project_id=?",
                    new String[]{projectId})) {
                while (c.moveToNext()) {
                    String path = c.getString(0);
                    if (underFolder(path, folder)) folderPaths.add(path);
                }
            }
            if (folderPaths.isEmpty()) throw DataException.notFound("folder");

            List<Records.FileRecord> files = new ArrayList<>();
            for (Records.FileRecord record : FileStore.listAll(context, projectId)) {
                if (underFolder(record.folderPath, folder)) files.add(record);
            }

            // Validate content first so a missing file cannot leave the folder half-moved.
            List<File> sources = new ArrayList<>();
            for (Records.FileRecord record : files) {
                File content = FileStore.contentFile(context, record);
                if (!content.isFile()) throw new DataException("stored file content is missing on disk", 410);
                sources.add(content);
            }

            List<TrashEntry> all = readAll();
            List<TrashEntry> created = new ArrayList<>();
            FolderMoveResult result = new FolderMoveResult();
            try {
                for (Records.FileRecord record : files) {
                    created.add(trashProjectContent(context, record));
                    result.filesMoved++;
                    result.bytesMoved += record.sizeBytes;
                }
            } catch (DataException | RuntimeException failure) {
                rollbackMoved(created, sources);
                throw failure;
            }

            db.beginTransaction();
            try {
                for (Records.FileRecord record : files) {
                    db.delete("files", "id=?", new String[]{record.id});
                }
                for (String path : folderPaths) {
                    db.delete("folders", "project_id=? AND path=?", new String[]{projectId, path});
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }

            all.addAll(created);
            writeAll(all);
            result.foldersDeleted = folderPaths.size();
            ProjectStore.touch(context, projectId);
            ProjectStore.logOperation(context, projectId, "folder.trash",
                    folder + " (" + result.filesMoved + " files)");
            return result;
        }
    }

    private static boolean underFolder(String candidate, String folder) {
        String path = candidate == null ? "" : candidate;
        return path.equals(folder) || path.startsWith(folder + "/");
    }

    /**
     * Best-effort rollback when a recursive folder move fails partway through:
     * already-moved content is put back so the folder is not left with missing files.
     */
    private void rollbackMoved(List<TrashEntry> created, List<File> sources) {
        for (int i = created.size() - 1; i >= 0; i--) {
            File dest = new File(trashDir, created.get(i).trashFileName);
            File src = sources.get(i);
            try {
                StorageLayout.ensure(src.getParentFile());
                if (!dest.renameTo(src)) {
                    copyFile(dest, src);
                    if (!dest.delete()) Log.w("TrashStore", "could not remove rolled-back trash copy");
                }
            } catch (Exception e) {
                Log.w("TrashStore", "could not roll back recycled project file", e);
            }
        }
    }

    /** Moves the bytes for a project file into the trash directory and builds its entry. Caller holds {@link #lock}. */
    private TrashEntry trashProjectContent(Context context, Records.FileRecord record) throws DataException {
        File src = FileStore.contentFile(context, record);
        TrashEntry e = new TrashEntry();
        e.id = StorageLayout.generateId();
        e.source = TrashEntry.SOURCE_PROJECT;
        e.projectId = record.projectId;
        e.fileId = record.id;
        e.originalFolder = record.folderPath == null ? "" : record.folderPath;
        e.originalName = record.originalName;
        e.originalPath = (e.originalFolder.isEmpty() ? "" : (e.originalFolder + "/")) + e.originalName;
        e.sizeBytes = record.sizeBytes;
        e.mimeType = record.mimeType;
        e.checksum = record.checksum == null ? "" : record.checksum;
        e.deletedAt = System.currentTimeMillis();
        e.trashFileName = e.id + "_" + PathGuard.sanitizeFileName(record.originalName);
        e.description = record.description == null ? "" : record.description;
        e.tags = record.tags == null ? "" : record.tags;
        File dest = new File(trashDir, e.trashFileName);
        StorageLayout.ensure(trashDir);
        if (!src.renameTo(dest)) {
            copyFile(src, dest);
            if (!src.delete()) {
                if (dest.exists()) dest.delete();
                throw new DataException("could not move project file to recycle bin", 500);
            }
        }
        return e;
    }

    public static class RestoreConflict {
        public final boolean exists;
        public final String destinationPath;
        public RestoreConflict(boolean exists, String destinationPath) { this.exists = exists; this.destinationPath = destinationPath; }
    }

    public RestoreConflict conflictForRestore(Context context, String id) throws DataException {
        synchronized (lock) {
            for (TrashEntry e : readAll()) {
                if (id != null && id.equals(e.id)) {
                    if (TrashEntry.SOURCE_PROJECT.equals(e.source)) {
                        String folder = e.originalFolder == null ? "" : e.originalFolder;
                        String safeFolder = PathGuard.normalizeRelative(folder);
                        String name = PathGuard.sanitizeFileName(e.originalName == null ? "restored" : e.originalName);
                        boolean exists = safeFolder != null && projectNameExists(context, e.projectId, safeFolder, name);
                        String dest = (safeFolder == null || safeFolder.isEmpty() ? "" : safeFolder + "/") + name;
                        return new RestoreConflict(exists, dest);
                    } else {
                        File dest = ContentStore.resolveSafePath(context, e.originalPath);
                        return new RestoreConflict(dest != null && dest.exists(), e.originalPath);
                    }
                }
            }
        }
        throw DataException.notFound("recycle bin item");
    }

    public static final int RESTORE_KEEP_BOTH = 0;
    public static final int RESTORE_REPLACE = 1;

    public void restore(Context context, String id) throws DataException {
        restore(context, id, RESTORE_KEEP_BOTH);
    }

    public void restore(Context context, String id, int conflictMode) throws DataException {
        synchronized (lock) {
            List<TrashEntry> all = readAll();
            TrashEntry found = null;
            for (TrashEntry e : all) { if (id != null && id.equals(e.id)) { found = e; break; } }
            if (found == null) throw DataException.notFound("recycle bin item");
            File src = new File(trashDir, found.trashFileName);
            if (!src.exists()) throw new DataException("recycle bin content is missing", 410);

            if (TrashEntry.SOURCE_PROJECT.equals(found.source)) {
                restoreProjectEntry(context, found, src, conflictMode);
            } else {
                restorePublicEntry(context, found, src, conflictMode);
            }
            removeById(all, id);
            writeAll(all);
        }
    }

    private void restorePublicEntry(Context context, TrashEntry found, File src, int conflictMode) throws DataException {
        File dest = ContentStore.resolveSafePath(context, found.originalPath);
        if (dest == null) throw new DataException("invalid original path", 400);
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        if (dest.exists()) {
            if (conflictMode == RESTORE_REPLACE) {
                if (dest.isDirectory()) {
                    // never replace a directory silently with a file; keep both
                    dest = uniqueName(dest);
                } else {
                    // move existing to trash as a safety backup then replace
                    moveExistingPublicToTrash(context, dest);
                }
            } else {
                dest = uniqueName(dest);
            }
        }
        if (!src.renameTo(dest)) {
            if (src.isDirectory()) copyDir(src, dest); else copyFile(src, dest);
            if (!deleteRecursive(src)) throw new DataException("could not restore item", 500);
        }
    }

    private void restoreProjectEntry(Context context, TrashEntry found, File src, int conflictMode) throws DataException {
        String folder = found.originalFolder == null ? "" : found.originalFolder;
        String safeFolder = PathGuard.normalizeRelative(folder);
        if (safeFolder == null) throw new DataException("invalid original folder", 400);
        FileStore.ensureFolder(context, found.projectId, safeFolder);

        String name = PathGuard.sanitizeFileName(found.originalName == null ? "restored" : found.originalName);
        Records.FileRecord existing = findProjectFile(context, found.projectId, safeFolder, name);
        if (existing != null) {
            if (conflictMode == RESTORE_REPLACE) {
                // Preserve existing by moving it to recycle bin before replacing.
                moveExistingProjectFileToTrashLocked(context, existing);
            } else {
                name = uniqueProjectName(context, found.projectId, safeFolder, name);
            }
        }

        StorageLayout layout = ContentStoreBridge.layout(context);
        String storageKey = StorageLayout.generateId();
        File dest = layout.contentFile(found.projectId, storageKey);
        StorageLayout.ensure(dest.getParentFile());
        if (!src.renameTo(dest)) {
            copyFile(src, dest);
            if (!src.delete()) {
                if (dest.exists()) dest.delete();
                throw new DataException("could not restore project file", 500);
            }
        }

        Records.FileRecord record = new Records.FileRecord();
        record.id = StorageLayout.generateId();
        record.projectId = found.projectId;
        record.originalName = name;
        record.storageKey = storageKey;
        record.folderPath = safeFolder;
        record.mimeType = found.mimeType == null ? "application/octet-stream" : found.mimeType;
        record.sizeBytes = dest.length();
        record.checksum = found.checksum;
        record.description = found.description == null ? "" : found.description;
        record.tags = found.tags == null ? "" : found.tags;
        long now = System.currentTimeMillis();
        record.createdAt = now;
        record.updatedAt = now;

        ContentValues values = new ContentValues();
        values.put("id", record.id);
        values.put("project_id", record.projectId);
        values.put("original_name", record.originalName);
        values.put("storage_key", record.storageKey);
        values.put("folder_path", record.folderPath);
        values.put("mime_type", record.mimeType);
        values.put("size_bytes", record.sizeBytes);
        values.put("checksum", record.checksum);
        values.put("description", record.description);
        values.put("tags", record.tags);
        values.put("created_at", record.createdAt);
        values.put("updated_at", record.updatedAt);
        SystemDatabase.get(context).getWritableDatabase().insertOrThrow("files", null, values);
        ProjectStore.logOperation(context, found.projectId, "file.restore", record.originalName);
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

    private static String uniqueProjectName(Context context, String projectId, String folder, String name) {
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        String candidate = name;
        for (int i = 1; i < 10000; i++) {
            if (!projectNameExists(context, projectId, folder, candidate)) return candidate;
            candidate = base + " (restored " + i + ")" + ext;
        }
        return base + " (restored " + System.currentTimeMillis() + ")" + ext;
    }

    private static boolean projectNameExists(Context context, String projectId, String folder, String name) {
        return findProjectFile(context, projectId, folder, name) != null;
    }

    private static Records.FileRecord findProjectFile(Context context, String projectId, String folder, String name) {
        SQLiteDatabase db = SystemDatabase.get(context).getReadableDatabase();
        try (android.database.Cursor c = db.rawQuery(
                "SELECT id,project_id,original_name,storage_key,folder_path,mime_type,size_bytes,checksum,description,tags,created_at,updated_at FROM files WHERE project_id=? AND folder_path=? AND original_name=? LIMIT 1",
                new String[]{projectId, folder == null ? "" : folder, name})) {
            if (c.moveToFirst()) {
                Records.FileRecord r = new Records.FileRecord();
                r.id = c.getString(0); r.projectId = c.getString(1); r.originalName = c.getString(2);
                r.storageKey = c.getString(3); r.folderPath = c.getString(4); r.mimeType = c.getString(5);
                r.sizeBytes = c.getLong(6); r.checksum = c.getString(7); r.description = c.getString(8);
                r.tags = c.getString(9); r.createdAt = c.getLong(10); r.updatedAt = c.getLong(11);
                return r;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void moveExistingPublicToTrash(Context context, File existing) throws DataException {
        // Best-effort safety: move replaced public file into trash metadata too.
        String root = ContentStore.getPublicFilesDir(context).getAbsolutePath();
        String p = existing.getAbsolutePath();
        String rel = p.startsWith(root) ? p.substring(root.length()) : existing.getName();
        if (rel.startsWith(File.separator)) rel = rel.substring(1);
        // use a direct entry creation to avoid re-locking public API
        TrashEntry e = new TrashEntry();
        e.id = StorageLayout.generateId();
        e.source = TrashEntry.SOURCE_PUBLIC;
        e.originalPath = rel;
        e.originalName = existing.getName();
        e.sizeBytes = existing.length();
        e.mimeType = guessMime(existing.getName());
        e.deletedAt = System.currentTimeMillis();
        e.trashFileName = e.id + "_" + PathGuard.sanitizeFileName(existing.getName());
        File dest = new File(trashDir, e.trashFileName);
        StorageLayout.ensure(trashDir);
        if (!existing.renameTo(dest)) {
            copyFile(existing, dest);
            if (!existing.delete()) { if (dest.exists()) dest.delete(); throw new DataException("could not replace existing file safely", 500); }
        }
        e.checksum = sha256(dest);
        // append to metadata by reading/writing within current lock context
        List<TrashEntry> all = readAll();
        all.add(e);
        writeAll(all);
    }

    private void moveExistingProjectFileToTrashLocked(Context context, Records.FileRecord record) throws DataException {
        TrashEntry e = trashProjectContent(context, record);
        SystemDatabase.get(context).getWritableDatabase().delete("files", "id=?", new String[]{record.id});
        ProjectStore.logOperation(context, record.projectId, "file.trash.replace", record.originalName);
        List<TrashEntry> all = readAll();
        all.add(e);
        writeAll(all);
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
