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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TransferManager {
    public interface Listener { void onChanged(TransferRecord record); }
    private static volatile TransferManager instance;
    private final Context app;
    private final TransferStore store;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Map<String, Boolean> cancelFlags = new ConcurrentHashMap<String, Boolean>();
    private final Map<String, Boolean> pauseFlags = new ConcurrentHashMap<String, Boolean>();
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

    public void pause(String id) {
        TransferRecord r = store.get(id);
        if (r != null && TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            r.status = TransferRecord.STATUS_PAUSED;
            r.error = "Paused (client must resume upload session)";
            update(r);
            return;
        }
        pauseFlags.put(id, Boolean.TRUE);
    }
    public void cancel(String id) {
        TransferRecord r = store.get(id);
        if (r != null && TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            r.status = TransferRecord.STATUS_CANCELED;
            r.error = "Canceled";
            update(r);
            return;
        }
        cancelFlags.put(id, Boolean.TRUE); pauseFlags.remove(id);
        if (r != null && !TransferRecord.STATUS_RUNNING.equals(r.status)) {
            // not actively running; clean up now
            r.status = TransferRecord.STATUS_CANCELED;
            r.error = "";
            if (r.localPath != null) deleteQuiet(new File(r.localPath));
            update(r);
            return;
        }
        run(id);
    }
    public void resume(String id) {
        TransferRecord r = store.get(id);
        if (r != null && TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            r.status = TransferRecord.STATUS_RUNNING;
            r.error = "Resume by sending next chunk to the upload session";
            update(r);
            return;
        }
        pauseFlags.remove(id); cancelFlags.remove(id); run(id);
    }
    public void retry(String id) {
        TransferRecord r = store.get(id);
        if (r != null && TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            // Resumable uploads are driven by API chunk sessions; cannot auto-replay bytes here.
            r.status = TransferRecord.STATUS_FAILED;
            if (r.error == null || r.error.isEmpty()) r.error = "Upload must be resumed by client using the upload session";
            update(r);
            return;
        }
        pauseFlags.remove(id); cancelFlags.remove(id); run(id);
    }

    private void run(final String id) {
        exec.execute(new Runnable() {
            @Override public void run() {
                TransferRecord r = store.get(id);
                if (r == null) return;
                if (TransferRecord.TYPE_DOWNLOAD.equals(r.type)) download(r);
            }
        });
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
