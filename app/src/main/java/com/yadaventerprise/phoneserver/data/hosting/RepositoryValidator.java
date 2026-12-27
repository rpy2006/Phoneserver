package com.yadaventerprise.phoneserver.data.hosting;

import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Validates and safely extracts repository ZIP archives.
 *
 * <p>Rejects path traversal, absolute paths, backslashes, symlinks, encrypted entries and
 * decompression bombs; skips VCS and secret-dotfiles so they never land in a served directory.
 */
public final class RepositoryValidator {

    public static final int MAX_ENTRIES = 5000;
    public static final long MAX_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L;
    public static final long MAX_SINGLE_ENTRY_BYTES = 16L * 1024L * 1024L;
    public static final int MAX_DEPTH = 12;
    private static final long MAX_COMPRESSION_RATIO = 200L;
    private static final int BUFFER_BYTES = 32 * 1024;

    private RepositoryValidator() {
    }

    public static final class ValidationException extends IOException {
        public ValidationException(String message) {
            super(SecretRedactor.redact(message));
        }
    }

    /** Extracts into {@code dest} and returns the single common source root (GitHub root folder). */
    public static File extract(File zip, File dest, RepositoryDownloader.Progress progress,
                               RepositoryDownloader.CancelFlag cancel)
            throws ValidationException, IOException {
        if (zip == null || !zip.isFile()) throw new ValidationException("Archive does not exist");
        if (dest == null) throw new ValidationException("Invalid extraction directory");
        StorageLayout.ensure(dest);
        SecurityPaths.restrict(dest);
        List<String> rootDirs = new ArrayList<>();
        long totalUncompressed = 0L;
        int entries = 0;

        try (ZipFile zf = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> enumeration = zf.entries();
            while (enumeration.hasMoreElements()) {
                if (cancel != null && cancel.isCancelled()) {
                    throw new RepositoryDownloader.CancelledException();
                }
                ZipEntry entry = enumeration.nextElement();
                if (++entries > MAX_ENTRIES) {
                    throw new ValidationException("Archive exceeds the 5000 file limit");
                }
                String normalized = validateEntry(entry);
                if (normalized == null) continue; // skipped VCS/hidden metadata
                if (entry.isDirectory()) {
                    File dir = safeTarget(dest, normalized);
                    StorageLayout.ensure(dir);
                    SecurityPaths.restrict(dir);
                    recordRoot(rootDirs, normalized);
                    continue;
                }
                long size = entry.getSize();
                if (size > MAX_SINGLE_ENTRY_BYTES || size < 0) {
                    throw new ValidationException("Archive contains an oversized file");
                }
                if (entry.getCompressedSize() > 0 && size > 0
                        && size / Math.max(1L, entry.getCompressedSize()) > MAX_COMPRESSION_RATIO) {
                    throw new ValidationException("Archive contains a highly compressed file");
                }
                totalUncompressed += Math.max(0L, size);
                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                    throw new ValidationException("Archive exceeds the 64 MB extraction limit");
                }
                File outFile = safeTarget(dest, normalized);
                recordRoot(rootDirs, normalized);
                File parent = outFile.getParentFile();
                if (parent != null) {
                    StorageLayout.ensure(parent);
                    SecurityPaths.restrict(parent);
                }
                try (InputStream in = zf.getInputStream(entry);
                     OutputStream out = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[BUFFER_BYTES];
                    long written = 0L;
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (cancel != null && cancel.isCancelled()) {
                            throw new RepositoryDownloader.CancelledException();
                        }
                        written += n;
                        if (written > MAX_SINGLE_ENTRY_BYTES
                                || totalUncompressed - size + written > MAX_UNCOMPRESSED_BYTES) {
                            throw new ValidationException("Archive exceeds extraction limits");
                        }
                        out.write(buf, 0, n);
                    }
                    out.flush();
                }
                SecurityPaths.restrict(outFile);
                if (progress != null) progress.onProgress(entries, Math.max(entries, zf.size()));
            }
        }
        if (rootDirs.isEmpty()) throw new ValidationException("Archive contains no project files");
        // GitHub zipballs wrap everything in one "<owner>-<repo>-<sha>/" folder.
        if (rootDirs.size() == 1) {
            File single = PathGuard.safeResolve(dest, rootDirs.get(0));
            if (single != null && single.isDirectory() && PathGuard.isInside(dest, single)) {
                return single;
            }
        }
        return dest;
    }

    /**
     * Returns a safe relative path, or null for harmless skipped entries (VCS/dotfiles).
     * Throws {@link ValidationException} for any traversal, absolute or symlink entry.
     */
    public static String validateEntryName(String name) throws ValidationException {
        if (name == null || name.isEmpty() || name.indexOf('\0') >= 0) {
            throw new ValidationException("Invalid archive entry name");
        }
        String value = name.replace('\\', '/');
        if (value.startsWith("/") || value.matches("^[A-Za-z]:/.*")) {
            throw new ValidationException("Archive contains an absolute path");
        }
        boolean directory = value.endsWith("/");
        if (directory) value = value.substring(0, value.length() - 1);
        String[] segments = value.split("/");
        if (segments.length > MAX_DEPTH) {
            throw new ValidationException("Archive directory nesting is too deep");
        }
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new ValidationException("Archive contains a path traversal entry");
            }
            if (segment.startsWith(".")) {
                // Skip .git/, .github/, .env, .DS_Store and other hidden metadata/secrets.
                return null;
            }
        }
        String normalized = String.join("/", segments) + (directory ? "/" : "");
        if (normalized.startsWith("../") || normalized.contains("/../")) {
            throw new ValidationException("Archive contains a path traversal entry");
        }
        return normalized;
    }

    /** Full entry validation including Unix symlink detection on API 26+. */
    static String validateEntry(ZipEntry entry) throws ValidationException {
        String normalized = validateEntryName(entry.getName());
        // ZipEntry.getUnixMode() is available on Android API 26+, not on plain-JVM java.util.zip.
        try {
            Object mode = ZipEntry.class.getMethod("getUnixMode").invoke(entry);
            if (mode instanceof Integer && (((Integer) mode) & 0xF000) == 0xA000) {
                throw new ValidationException("Archive contains a symbolic link");
            }
        } catch (NoSuchMethodException ignored) {
            // Plain JVM host; path traversal and size caps still apply.
        } catch (ValidationException e) {
            throw e;
        } catch (Exception ignored) {
        }
        return normalized;
    }

    private static File safeTarget(File root, String relative) throws ValidationException {
        String clean = relative.endsWith("/") ? relative.substring(0, relative.length() - 1) : relative;
        File target = PathGuard.safeResolve(root, clean);
        if (target == null || !PathGuard.isInside(root, target)) {
            throw new ValidationException("Archive entry escapes the deployment directory");
        }
        return target;
    }

    private static void recordRoot(List<String> rootDirs, String normalized) {
        int slash = normalized.indexOf('/');
        if (slash > 0) {
            String candidate = normalized.substring(0, slash);
            if (!rootDirs.contains(candidate)) rootDirs.add(candidate);
        }
    }
}
