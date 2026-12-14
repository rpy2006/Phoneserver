package com.yadaventerprise.phoneserver.data.storage;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.files.FileVersionStore;
import com.yadaventerprise.phoneserver.model.ExternalEntry;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Copies files out of a granted SAF tree into the existing public file store.
 *
 * Imports never write through a tree URI and never create a second served file
 * system: everything lands under {@link ContentStore#getPublicFilesDir(Context)}
 * through the same safe path resolver as uploads. Overwrites are snapshotted
 * into the existing version store and each copy is checksummed while streaming.
 */
public final class ExternalImportManager {

    /** Same ceiling used for ordinary uploads; protects the device from huge OTG copies. */
    public static final long MAX_FILE_BYTES = ContentStore.DEFAULT_MAX_UPLOAD_BYTES;
    private static final int MAX_FILES = 5000;
    private static final int MAX_DEPTH = 16;
    private static final int BUFFER_SIZE = 16384;

    private ExternalImportManager() {
    }

    public static final class Result {
        public int files;
        public int folders;
        public long bytes;
        public String lastRelativePath;
        public String lastChecksum;
        public final List<String> errors = new ArrayList<String>();

        public boolean isEmpty() {
            return files == 0 && folders == 0 && errors.isEmpty();
        }

        public String summary() {
            StringBuilder out = new StringBuilder();
            out.append("Imported ").append(files).append(files == 1 ? " file" : " files");
            if (folders > 0) out.append(" in ").append(folders).append(folders == 1 ? " folder" : " folders");
            out.append(" (").append(formatBytes(bytes)).append(")");
            if (!errors.isEmpty()) out.append(", ").append(errors.size()).append(" skipped");
            return out.toString();
        }

        private static String formatBytes(long value) {
            if (value < 1024) return value + " B";
            if (value < 1024 * 1024) return String.format(Locale.US, "%.1f KB", value / 1024.0);
            return String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024.0));
        }
    }

    public static Result importEntry(Context context, String treeUri, ExternalEntry entry, String destFolder) {
        Result result = new Result();
        if (entry == null) {
            result.errors.add("Nothing selected");
            return result;
        }
        String folder = PathGuard.normalizeRelative(destFolder);
        if (folder == null) {
            result.errors.add("Invalid destination folder");
            return result;
        }
        try {
            importRecursive(context, treeUri, entry, folder, 0, result);
        } catch (Exception e) {
            result.errors.add(describe(entry, e));
        }
        return result;
    }

    public static Result importEntries(Context context, String treeUri, List<ExternalEntry> entries, String destFolder) {
        Result result = new Result();
        if (entries == null || entries.isEmpty()) return result;
        String folder = PathGuard.normalizeRelative(destFolder);
        if (folder == null) {
            result.errors.add("Invalid destination folder");
            return result;
        }
        for (ExternalEntry entry : entries) {
            if (result.files >= MAX_FILES) {
                result.errors.add("Import stopped at " + MAX_FILES + " files");
                break;
            }
            try {
                importRecursive(context, treeUri, entry, folder, 0, result);
            } catch (Exception e) {
                result.errors.add(describe(entry, e));
            }
        }
        return result;
    }

    private static void importRecursive(Context context, String treeUri, ExternalEntry entry,
                                        String folder, int depth, Result result) throws Exception {
        if (entry.isDir) {
            if (depth >= MAX_DEPTH) {
                result.errors.add(describe(entry, new IOException("Folder is nested too deeply")));
                return;
            }
            String childFolder = ExternalStoragePaths.join(folder, entry.name);
            if (childFolder == null) {
                result.errors.add(describe(entry, new IOException("Unsafe folder name")));
                return;
            }
            result.folders++;
            List<ExternalEntry> children = ExternalDocumentSource.list(context, treeUri, entry.documentId);
            for (ExternalEntry child : children) {
                if (result.files >= MAX_FILES) {
                    result.errors.add("Import stopped at " + MAX_FILES + " files");
                    return;
                }
                try {
                    importRecursive(context, treeUri, child, childFolder, depth + 1, result);
                } catch (Exception e) {
                    result.errors.add(describe(child, e));
                }
            }
            return;
        }

        if (result.files >= MAX_FILES) {
            result.errors.add("Import stopped at " + MAX_FILES + " files");
            return;
        }
        importFile(context, treeUri, entry, folder, result);
    }

    private static void importFile(Context context, String treeUri, ExternalEntry entry,
                                   String folder, Result result) throws Exception {
        long declared = entry.size;
        if (declared > MAX_FILE_BYTES) {
            throw new IOException("File exceeds the " + (MAX_FILE_BYTES / (1024 * 1024)) + " MB import limit");
        }
        String relative = ExternalStoragePaths.join(folder, entry.name);
        if (relative == null) throw new IOException("Unsafe file name");

        File dest = ContentStore.resolveSafePath(context, relative);
        if (dest == null) throw new IOException("Unsafe destination path");
        File parent = dest.getParentFile();
        if (parent == null || (!parent.exists() && !parent.mkdirs()) || !parent.isDirectory()) {
            throw new IOException("Could not create the destination folder");
        }
        if (dest.isDirectory()) {
            String unique = uniqueFileName(dest.getParentFile(), dest.getName());
            relative = ExternalStoragePaths.join(folder, unique);
            if (relative == null) throw new IOException("Unsafe destination name");
            dest = ContentStore.resolveSafePath(context, relative);
            if (dest == null) throw new IOException("Unsafe destination path");
        }
        if (dest.exists() && dest.isFile()) {
            FileVersionStore.get(context).snapshotPublicFile(context, dest, relative, "before-external-import");
        }

        File temp = new File(parent, ".external-import-" + StorageLayout.generateId() + ".tmp");
        long copied = 0;
        String checksum;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = ExternalDocumentSource.open(context, treeUri, entry);
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    copied += read;
                    if (copied > MAX_FILE_BYTES) {
                        throw new IOException("File exceeds the " + (MAX_FILE_BYTES / (1024 * 1024)) + " MB import limit");
                    }
                    digest.update(buffer, 0, read);
                    out.write(buffer, 0, read);
                }
                out.flush();
            }
            if (declared >= 0 && copied != declared) {
                throw new IOException("File changed while importing (expected " + declared + " bytes, got " + copied + ")");
            }
            checksum = toHex(digest.digest());
            if (!temp.renameTo(dest)) {
                throw new IOException("Could not save the imported file");
            }
        } catch (Exception e) {
            if (temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
            throw e;
        }
        ContentStore.scanFile(context, dest);
        result.files++;
        result.bytes += copied;
        result.lastRelativePath = relative;
        result.lastChecksum = checksum;
    }

    private static String uniqueFileName(File dir, String name) {
        if (!new File(dir, name).exists()) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i <= 999; i++) {
            String candidate = base + " (" + i + ")" + extension;
            if (!new File(dir, candidate).exists()) return candidate;
        }
        return StorageLayout.generateId() + extension;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(Character.forDigit((b >> 4) & 0xF, 16));
            out.append(Character.forDigit(b & 0xF, 16));
        }
        return out.toString();
    }

    private static String describe(ExternalEntry entry, Exception error) {
        String name = entry == null || entry.name == null ? "item" : entry.name;
        String message = error.getMessage();
        return name + ": " + (message == null || message.isEmpty() ? "import failed" : message);
    }
}
