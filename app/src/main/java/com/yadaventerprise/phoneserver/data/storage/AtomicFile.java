package com.yadaventerprise.phoneserver.data.storage;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/**
 * Shared helpers for publishing backup files atomically.
 *
 * Every write goes to a unique sibling temporary file and is published with a
 * single rename. A pre-existing target is kept in a unique sibling until the
 * new file is in place, so an interruption never silently destroys the
 * previous file and a stale temp file from an interrupted run is never reused.
 */
public final class AtomicFile {

    private static final String TEMP_SUFFIX = ".tmp";

    private AtomicFile() {
    }

    /** Creates the path of a fresh, not-yet-existing temporary file beside {@code target}. */
    public static File tempFile(File target, String tag) throws IOException {
        if (target == null) throw new IOException("null target file");
        File dir = target.getAbsoluteFile().getParentFile();
        if (dir == null) throw new IOException("target file has no parent directory");
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("could not create directory " + dir.getAbsolutePath());
        }
        String prefix = target.getName() + "." + sanitize(tag);
        for (int attempt = 0; attempt < 32; attempt++) {
            File tmp = new File(dir,
                    prefix + "-" + UUID.randomUUID().toString().replace("-", "") + TEMP_SUFFIX);
            // Never truncate a file left behind by an interrupted operation.
            if (!tmp.exists()) return tmp;
        }
        throw new IOException("could not allocate a unique temporary file");
    }

    /**
     * Publishes {@code tmp} at {@code target}. When the target already exists
     * it is moved aside first and removed only after the new file is in place;
     * if the rename fails the previous file is restored.
     */
    public static void publish(File tmp, File target) throws IOException {
        if (tmp == null || !tmp.isFile()) throw new IOException("temporary file is missing");
        if (target == null) throw new IOException("null target file");
        File previous = null;
        if (target.exists()) {
            previous = tempFile(target, "prev");
            if (!target.renameTo(previous)) {
                throw new IOException("could not preserve existing file while replacing it");
            }
        }
        if (!tmp.renameTo(target)) {
            if (previous != null && previous.exists() && !target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                previous.renameTo(target);
            }
            throw new IOException("could not finalise file " + target.getName());
        }
        if (previous != null && previous.exists()) {
            //noinspection ResultOfMethodCallIgnored
            previous.delete();
        }
    }

    /** Deletes a file if it exists, ignoring cleanup failures. */
    public static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /**
     * Removes temporary siblings left in a directory by interrupted
     * operations. Only files matching the unique name produced by
     * {@link #tempFile(File, String)} are touched; final archives and unrelated
     * files are never removed here.
     */
    public static void cleanupTempArtifacts(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child == null || !child.isFile()) continue;
            if (child.getName().matches(".*\\.[A-Za-z0-9_-]+-[0-9a-f]{32}\\.tmp")) {
                deleteQuietly(child);
            }
        }
    }

    private static String sanitize(String tag) {
        if (tag == null || tag.isEmpty()) return "tmp";
        StringBuilder sb = new StringBuilder(tag.length());
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? "tmp" : sb.toString();
    }
}
