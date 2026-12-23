package com.yadaventerprise.phoneserver.data.transfer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TransferManager {
    public interface Listener { void onChanged(TransferRecord record); }
    /** Optional pre-connection check for download URLs, executed on the transfer worker. */
    public interface DownloadGuard { void validate(String url) throws Exception; }
    private static volatile TransferManager instance;
    private final Context app;
    private final TransferStore store;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Map<String, Boolean> cancelFlags = new ConcurrentHashMap<String, Boolean>();
    private final Map<String, Boolean> pauseFlags = new ConcurrentHashMap<String, Boolean>();
    private final Map<String, String> lastNotifiedStatus = new ConcurrentHashMap<String, String>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private volatile DownloadGuard downloadGuard;
    private final Handler main = new Handler(Looper.getMainLooper());

    private TransferManager(Context context) {
        this.app = context.getApplicationContext();
        this.store = TransferStore.get(app);
    }
    public static TransferManager get(Context context) {
        if (instance == null) {
            synchronized (TransferManager.class) {
                if (instance == null) instance = new TransferManager(context);
            }
        }
        return instance;
    }

    public TransferRecord enqueueDownload(String url, String name, File destDir) {
        TransferRecord r = new TransferRecord();
        r.id = StorageLayout.generateId();
        r.type = TransferRecord.TYPE_DOWNLOAD;
        r.name = name == null || name.trim().isEmpty() ? "download" : name.trim();
        r.remoteUrl = url;
        StorageLayout.ensure(destDir);
        r.localPath = new File(destDir, r.name).getAbsolutePath();
        r.createdAt = System.currentTimeMillis();
        r.updatedAt = r.createdAt;
        r.status = TransferRecord.STATUS_QUEUED;
        store.upsert(r);
        run(r.id);
        return r;
    }

    public TransferRecord recordLocalUpload(String projectId, String folderPath, String name, long totalBytes) {
        TransferRecord r = new TransferRecord();
        r.id = StorageLayout.generateId();
        r.type = TransferRecord.TYPE_UPLOAD;
        r.name = name == null || name.trim().isEmpty() ? "upload" : name.trim();
        r.projectId = projectId == null ? "" : projectId;
        r.folderPath = folderPath == null ? "" : folderPath;
        r.totalBytes = totalBytes;
        r.createdAt = System.currentTimeMillis();
        r.updatedAt = r.createdAt;
        r.status = TransferRecord.STATUS_RUNNING;
        store.upsert(r);
        return r;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    public void setDownloadGuard(DownloadGuard guard) {
        this.downloadGuard = guard;
    }

    public void update(TransferRecord r) { if (r != null) { r.updatedAt = System.currentTimeMillis(); store.upsert(r); } }

    public TransferRecord recordUploadSession(String projectId, String folderPath, String name, long totalBytes, String sessionId, String expectedChecksum) {
        TransferRecord r = new TransferRecord();
        r.id = sessionId == null || sessionId.isEmpty() ? StorageLayout.generateId() : "up-" + sessionId;
        r.type = TransferRecord.TYPE_UPLOAD;
        r.name = name == null || name.trim().isEmpty() ? "upload" : name.trim();
        r.projectId = projectId == null ? "" : projectId;
        r.folderPath = folderPath == null ? "" : folderPath;
        r.totalBytes = totalBytes;
        r.sessionId = sessionId == null ? "" : sessionId;
        r.expectedChecksum = expectedChecksum == null ? "" : expectedChecksum;
        r.createdAt = System.currentTimeMillis();
        r.updatedAt = r.createdAt;
        r.status = TransferRecord.STATUS_RUNNING;
        r.resumable = true;
        store.upsert(r);
        return r;
    }

    public void syncUploadSession(String sessionId, long received, long total, String status, String error, String checksum) {
        if (sessionId == null || sessionId.isEmpty()) return;
        String id = "up-" + sessionId;
        TransferRecord r = store.get(id);
        if (r == null) return;
        r.transferredBytes = received;
        if (total >= 0) r.totalBytes = total;
        if (status != null) r.status = status;
        if (error != null) r.error = error;
        if (checksum != null && !checksum.isEmpty()) r.checksum = checksum;
        r.updatedAt = System.currentTimeMillis();
        store.upsert(r);
    }

    public void pause(String id) { pauseFlags.put(id, Boolean.TRUE); }
    public void cancel(String id) {
        cancelFlags.put(id, Boolean.TRUE); pauseFlags.remove(id);
        TransferRecord r = store.get(id);
        if (r != null && !TransferRecord.STATUS_RUNNING.equals(r.status) && !TransferRecord.STATUS_QUEUED.equals(r.status)) {
            r.status = TransferRecord.STATUS_CANCELED;
            r.error = "Canceled";
            if (TransferRecord.TYPE_DOWNLOAD.equals(r.type) && r.localPath != null) deleteQuiet(new File(r.localPath));
            if (TransferRecord.TYPE_UPLOAD.equals(r.type)) cleanupUpload(r);
            update(r);
            return;
        }
        run(id); // let running worker observe cancel
    }
    public void resume(String id) { pauseFlags.remove(id); cancelFlags.remove(id); run(id); }
    public void retry(String id) { pauseFlags.remove(id); cancelFlags.remove(id); run(id); }

    public TransferRecord enqueueUpload(File source, String projectId, String folderPath, String name, String mimeType, String expectedChecksum) {
        TransferRecord r = new TransferRecord();
        r.id = StorageLayout.generateId();
        r.type = TransferRecord.TYPE_UPLOAD;
        r.name = name == null || name.trim().isEmpty() ? source.getName() : name.trim();
        r.localPath = source.getAbsolutePath();
        r.projectId = projectId == null ? "" : projectId;
        r.folderPath = folderPath == null ? "" : folderPath;
        r.mimeType = mimeType == null ? "" : mimeType;
        r.expectedChecksum = expectedChecksum == null ? "" : expectedChecksum.trim().toLowerCase();
        r.totalBytes = source.length();
        r.createdAt = System.currentTimeMillis();
        r.updatedAt = r.createdAt;
        r.status = TransferRecord.STATUS_QUEUED;
        r.resumable = true;
        store.upsert(r);
        run(r.id);
        return r;
    }

    public void recoverInterrupted() {
        for (TransferRecord r : store.list()) {
            if (TransferRecord.STATUS_RUNNING.equals(r.status) || TransferRecord.STATUS_QUEUED.equals(r.status)) {
                r.status = TransferRecord.STATUS_PAUSED;
                r.error = "Interrupted; ready to resume";
                r.updatedAt = System.currentTimeMillis();
                store.upsert(r);
            }
        }
    }

    public void resumeInterrupted() {
        for (TransferRecord r : store.list()) {
            if (TransferRecord.STATUS_PAUSED.equals(r.status) && "Interrupted; ready to resume".equals(r.error)) {
                resume(r.id);
            }
        }
    }

    private void run(final String id) {
        exec.execute(new Runnable() {
            @Override public void run() {
                TransferRecord r = store.get(id);
                if (r == null) return;
                if (TransferRecord.TYPE_DOWNLOAD.equals(r.type)) download(r);
                else if (TransferRecord.TYPE_UPLOAD.equals(r.type) && r.localPath != null && !r.localPath.isEmpty()) uploadProjectFile(r);
            }
        });
    }

    private void uploadProjectFile(TransferRecord r) {
        try {
            if (Boolean.TRUE.equals(cancelFlags.get(r.id))) {
                r.status = TransferRecord.STATUS_CANCELED; r.error = "Canceled"; touch(r);
                cancelFlags.remove(r.id); return;
            }
            File src = new File(r.localPath);
            if (!src.exists() || !src.isFile()) throw new RuntimeException("Source file is missing");
            r.totalBytes = src.length();
            r.status = TransferRecord.STATUS_RUNNING; r.error = ""; touch(r);

            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore us = com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(app);
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.Session s = null;
            if (r.sessionId != null && !r.sessionId.isEmpty()) s = us.get(r.sessionId);
            if (s == null) {
                s = us.create(app, r.projectId, r.folderPath, r.name, r.mimeType, r.totalBytes, "", "", r.expectedChecksum, r.localPath);
                r.sessionId = s.id;
                r.resumable = true;
                touch(r);
            }
            if (!"active".equals(s.status)) {
                // recreate session if stale/completed marker mismatch
                s = us.create(app, r.projectId, r.folderPath, r.name, r.mimeType, r.totalBytes, "", "", r.expectedChecksum, r.localPath);
                r.sessionId = s.id; r.transferredBytes = 0; touch(r);
            }
            r.transferredBytes = s.receivedBytes;
            touch(r);

            byte[] buf = new byte[8192];
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(src, "r")) {
                while (s.receivedBytes < r.totalBytes) {
                    if (Boolean.TRUE.equals(cancelFlags.get(r.id))) {
                        us.remove(s.id);
                        r.status = TransferRecord.STATUS_CANCELED; r.error = "Canceled"; touch(r);
                        try { if (src.exists() && src.getAbsolutePath().contains("/file-management/upload-staging/")) src.delete(); } catch (Exception ignored) {}
                        return;
                    }
                    if (Boolean.TRUE.equals(pauseFlags.get(r.id))) {
                        r.status = TransferRecord.STATUS_PAUSED; r.error = "Paused"; touch(r);
                        return;
                    }
                    raf.seek(s.receivedBytes);
                    int n = raf.read(buf);
                    if (n <= 0) break;
                    s = us.append(s.id, s.receivedBytes, buf, n);
                    r.transferredBytes = s.receivedBytes;
                    touch(r);
                }
            }

            if (r.totalBytes >= 0 && r.transferredBytes != r.totalBytes) {
                r.status = TransferRecord.STATUS_PAUSED; r.error = "Upload incomplete"; touch(r); return;
            }
            // verify checksum if expected
            File part = new File(s.tempPath);
            if (r.expectedChecksum != null && !r.expectedChecksum.isEmpty()) {
                String actual = sha256(part);
                if (!r.expectedChecksum.equalsIgnoreCase(actual)) {
                    us.mark(s.id, "failed");
                    r.status = TransferRecord.STATUS_FAILED; r.error = "Checksum mismatch"; r.checksum = actual; touch(r); return;
                }
                r.checksum = actual;
            } else {
                r.checksum = sha256(part);
            }
            // commit
            try (java.io.FileInputStream in = new java.io.FileInputStream(part)) {
                com.yadaventerprise.phoneserver.data.storage.FileStore.upload(app, r.projectId, r.folderPath, r.name, r.mimeType, in, r.transferredBytes, "", "");
            }
            us.remove(s.id);
            try { if (part.exists()) part.delete(); } catch (Exception ignored) {}
            // clean staged source
            try { if (src.exists() && src.getAbsolutePath().contains("/file-management/upload-staging/")) src.delete(); } catch (Exception ignored) {}
            r.status = TransferRecord.STATUS_COMPLETED; r.error = ""; r.updatedAt = System.currentTimeMillis(); touch(r);
        } catch (Exception e) {
            // Keep partial session for resume when possible.
            if (r.sessionId != null && !r.sessionId.isEmpty() && !Boolean.TRUE.equals(cancelFlags.get(r.id))) {
                r.status = TransferRecord.STATUS_PAUSED;
                r.error = (e.getMessage() == null ? "Upload interrupted" : e.getMessage()) + " (can resume)";
            } else {
                r.status = TransferRecord.STATUS_FAILED;
                r.error = e.getMessage() == null ? "Upload failed" : e.getMessage();
            }
            touch(r);
        } finally {
            cancelFlags.remove(r.id);
            pauseFlags.remove(r.id);
        }
    }

    private void download(TransferRecord r) {
        RandomAccessFile raf = null;
        HttpURLConnection conn = null;
        try {
            if (Boolean.TRUE.equals(cancelFlags.get(r.id))) {
                r.status = TransferRecord.STATUS_CANCELED; r.error = ""; touch(r);
                deleteQuiet(new File(r.localPath));
                cancelFlags.remove(r.id);
                return;
            }
            r.status = TransferRecord.STATUS_RUNNING; r.error = ""; touch(r);
            File outFile = new File(r.localPath);
            File parent = outFile.getParentFile(); if (parent != null) StorageLayout.ensure(parent);
            long existing = outFile.exists() ? outFile.length() : 0;
            if (r.transferredBytes > existing) r.transferredBytes = existing;
            // if existing partial data but unknown resumability, try range probe on resume


            DownloadGuard guard = downloadGuard;
            if (guard != null) guard.validate(r.remoteUrl);
            URL url = new URL(r.remoteUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("GET");
            if (r.transferredBytes > 0) {
                conn.setRequestProperty("Range", "bytes=" + r.transferredBytes + "-");
            }
            int code = conn.getResponseCode();
            InputStream in;
            long start = 0;
            if (code == 206) {
                start = r.transferredBytes;
                r.resumable = true;
                in = conn.getInputStream();
                String cr = conn.getHeaderField("Content-Range"); // bytes start-end/total
                if (cr != null && cr.contains("/")) {
                    String total = cr.substring(cr.lastIndexOf('/') + 1).trim();
                    try { if (!"*".equals(total)) r.totalBytes = Long.parseLong(total); } catch (Exception ignored) {}
                }
            } else if (code == 200) {
                // server ignored range; restart from zero
                start = 0;
                r.transferredBytes = 0;
                in = conn.getInputStream();
                int len = conn.getContentLength();
                if (len > 0) r.totalBytes = len;
                r.resumable = conn.getHeaderField("Accept-Ranges") != null;
            } else {
                throw new RuntimeException("HTTP " + code);
            }

            raf = new RandomAccessFile(outFile, "rw");
            raf.seek(start);
            byte[] buf = new byte[8192];
            int n;
            MessageDigest md = null;
            // checksum only reliable for full download from zero
            if (start == 0) { try { md = MessageDigest.getInstance("SHA-256"); } catch (Exception ignored) {} }
            while ((n = in.read(buf)) != -1) {
                if (Boolean.TRUE.equals(cancelFlags.get(r.id))) {
                    r.status = TransferRecord.STATUS_CANCELED; touch(r);
                    try { raf.close(); } catch (Exception ignored) {}
                    // keep partial file for possible manual cleanup? better remove to avoid confusion
                    // but resumable means keep; canceled means user asked to stop - keep partial for resume? No, cancel.
                    // We'll keep file only when paused; cancel removes partial.
                    deleteQuiet(outFile);
                    return;
                }
                if (Boolean.TRUE.equals(pauseFlags.get(r.id))) {
                    r.status = TransferRecord.STATUS_PAUSED; touch(r);
                    return;
                }
                raf.write(buf, 0, n);
                r.transferredBytes += n;
                if (md != null) md.update(buf, 0, n);
                touch(r);
            }
            if (r.totalBytes > 0 && r.transferredBytes != r.totalBytes) {
                // incomplete
                r.status = TransferRecord.STATUS_PAUSED;
                r.error = "Connection ended before download completed";
                touch(r);
                return;
            }
            r.status = TransferRecord.STATUS_COMPLETED;
            r.updatedAt = System.currentTimeMillis();
            if (md != null && start == 0) r.checksum = toHex(md.digest());
            // if resumed, compute checksum from file
            if ((r.checksum == null || r.checksum.isEmpty()) && outFile.exists()) r.checksum = sha256(outFile);
            r.error = "";
            touch(r);
        } catch (Exception e) {
            r.status = TransferRecord.STATUS_FAILED;
            r.error = e.getMessage() == null ? "Transfer failed" : e.getMessage();
            touch(r);
        } finally {
            try { if (raf != null) raf.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private void touch(TransferRecord r) {
        r.updatedAt = System.currentTimeMillis();
        store.upsert(r);
        if (r.status == null) return;
        String previous = lastNotifiedStatus.put(r.id, r.status);
        if (previous == null || !previous.equals(r.status)) {
            try {
                com.yadaventerprise.phoneserver.service.TransferNotificationHelper.notify(app, r);
            } catch (Exception ignored) { }
            for (Listener listener : listeners) {
                try {
                    listener.onChanged(r);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void cleanupUpload(TransferRecord r) {
        try {
            if (r.sessionId != null && !r.sessionId.isEmpty()) UploadSessionStore.get(app).remove(r.sessionId);
        } catch (Exception ignored) {}
        try {
            if (r.localPath != null && r.localPath.contains("/file-management/upload-staging/")) deleteQuiet(new File(r.localPath));
        } catch (Exception ignored) {}
    }

    private static void deleteQuiet(File f) { try { if (f != null && f.exists()) f.delete(); } catch (Exception ignored) {} }
    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) { sb.append(Character.forDigit((b>>4)&0xF,16)); sb.append(Character.forDigit(b&0xF,16)); }
        return sb.toString();
    }
    private static String sha256(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192]; int n; while ((n=in.read(buf))!=-1) md.update(buf,0,n); return toHex(md.digest());
        } catch (Exception e) { return ""; }
    }
}
