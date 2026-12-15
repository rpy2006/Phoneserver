package com.yadaventerprise.phoneserver.data.sync;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.files.FileVersionStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Background WebDAV sync engine. No external dependencies.
 *
 * Modes: upload (local -&gt; remote), download (remote -&gt; local), two-way.
 * Conflict policies: keep both (default), prefer local, prefer remote.
 * A small encrypted baseline prevents re-copying the same file on every run.
 */
public final class SyncManager {
    private static volatile SyncManager instance;

    private final Context app;
    private final SyncStore store;
    private final SyncStateStore states;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<String, Boolean> cancelFlags = new ConcurrentHashMap<String, Boolean>();
    private final Map<String, Boolean> pauseFlags = new ConcurrentHashMap<String, Boolean>();

    private SyncManager(Context context) {
        this.app = context.getApplicationContext();
        this.store = SyncStore.get(app);
        this.states = SyncStateStore.get(app);
    }

    public static SyncManager get(Context context) {
        if (instance == null) {
            synchronized (SyncManager.class) {
                if (instance == null) instance = new SyncManager(context);
            }
        }
        return instance;
    }

    public SyncRun start(String configId) {
        SyncConfig config = store.config(configId);
        if (config == null) throw new IllegalArgumentException("Sync config not found");
        if (!config.enabled) throw new IllegalArgumentException("Sync config is disabled");
        SyncSupport.validateWebDavUrl(config.remoteUrl);
        String local = PathGuard.normalizeRelative(config.localPath);
        if (local == null) throw new IllegalArgumentException("Invalid local path");

        SyncRun run = new SyncRun();
        run.id = StorageLayout.generateId();
        run.configId = config.id;
        run.configName = config.name;
        run.mode = config.mode;
        run.status = SyncRun.STATUS_RUNNING;
        run.startedAt = System.currentTimeMillis();
        run.message = "Starting";
        store.upsertRun(run);
        log(run, "info", "start", config.localPath, "Sync started (" + config.mode + ")");

        final String runId = run.id;
        final String id = config.id;
        executor.execute(new Runnable() {
            @Override public void run() {
                execute(runId, id);
            }
        });
        return run;
    }

    /** Pause stops after the current file operation; Resume starts a new idempotent run. */
    public void pause(String runId) {
        if (runId != null) pauseFlags.put(runId, Boolean.TRUE);
    }

    public void resume(String configId) {
        pauseFlags.clear();
        cancelFlags.clear();
        start(configId);
    }

    public void cancel(String runId) {
        if (runId == null) return;
        cancelFlags.put(runId, Boolean.TRUE);
        pauseFlags.remove(runId);
    }

    private void execute(String runId, String configId) {
        SyncRun run = store.run(runId);
        if (run == null) return;
        SyncConfig config = null;
        try {
            config = store.config(configId);
            if (config == null) throw new IllegalArgumentException("Sync config missing");
            if (!"webdav".equals(config.provider)) {
                throw new IllegalArgumentException("Only WebDAV is supported in Step 6");
            }
            String remoteUrl = SyncSupport.validateWebDavUrl(config.remoteUrl);
            String local = PathGuard.normalizeRelative(config.localPath);
            if (local == null) throw new IllegalArgumentException("Invalid local path");
            File localRoot = PathGuard.safeResolve(ContentStore.getPublicFilesDir(app), local);
            if (localRoot == null) throw new IllegalArgumentException("Invalid local path");
            StorageLayout.ensure(localRoot);

            WebDavSyncClient client = new WebDavSyncClient(
                    remoteUrl, config.username, config.password, config.bearerToken);
            syncDir(client, config, localRoot, "", 0, run);

            if (Boolean.TRUE.equals(cancelFlags.get(runId))) {
                run.status = SyncRun.STATUS_CANCELED;
                run.message = "Canceled by user";
            } else if (Boolean.TRUE.equals(pauseFlags.get(runId))) {
                run.status = SyncRun.STATUS_PAUSED;
                run.message = "Paused by user";
            } else if (run.errors > 0) {
                run.status = SyncRun.STATUS_FAILED;
                run.message = "Completed with errors";
            } else {
                run.status = SyncRun.STATUS_COMPLETED;
                run.message = "Completed";
            }
        } catch (Exception e) {
            run.errors++;
            run.status = SyncRun.STATUS_FAILED;
            run.message = SyncSupport.safeMessage(e.getMessage());
            log(run, "error", "error", config == null ? "" : config.localPath, run.message);
        } finally {
            run.endedAt = System.currentTimeMillis();
            store.upsertRun(run);
            if (config != null) {
                config.lastRunAt = run.endedAt;
                config.lastStatus = run.status;
                config.lastError = SyncRun.STATUS_COMPLETED.equals(run.status) ? "" : run.message;
                config.updatedAt = System.currentTimeMillis();
                store.upsert(config);
            }
            cancelFlags.remove(runId);
            pauseFlags.remove(runId);
        }
    }

    private void syncDir(WebDavSyncClient client, SyncConfig config, File localRoot,
                         String relative, int depth, SyncRun run) throws Exception {
        if (shouldStop(run)) return;
        if (limitReached(run, relative)) return;
        if (depth > SyncSupport.MAX_DEPTH) {
            log(run, "warn", "scan", relative, "Folder depth limit reached; skipped");
            run.filesSkipped++;
            return;
        }

        File localDir = PathGuard.safeResolve(localRoot, relative);
        if (localDir == null) throw new IOException("Invalid local folder");
        if (!localDir.exists()) {
            if (isDownloadMode(config)) StorageLayout.ensure(localDir);
            else return;
        }

        List<WebDavSyncClient.RemoteEntry> remote = new ArrayList<WebDavSyncClient.RemoteEntry>();
        try {
            remote.addAll(client.list(relative));
        } catch (Exception e) {
            log(run, "warn", "scan", relative, "Remote list failed: " + SyncSupport.safeMessage(e.getMessage()));
            if (isDownloadMode(config)) throw e;
        }

        Map<String, WebDavSyncClient.RemoteEntry> remoteMap =
                new LinkedHashMap<String, WebDavSyncClient.RemoteEntry>();
        for (WebDavSyncClient.RemoteEntry entry : remote) {
            if (entry == null || !PathGuard.isValidSegment(entry.name)) {
                log(run, "warn", "scan", relative, "Skipped unsafe remote name");
                continue;
            }
            remoteMap.put(entry.name, entry);
        }

        File[] children = localDir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (shouldStop(run)) return;
                if (limitReached(run, relative)) return;
                String name = child.getName();
                if (PathGuard.isHidden(name) || (!child.isFile() && !child.isDirectory())) continue;
                String childRel = SyncSupport.joinRelative(relative, name);
                WebDavSyncClient.RemoteEntry remoteEntry = remoteMap.remove(name);

                if (child.isDirectory()) {
                    if (remoteEntry != null && !remoteEntry.dir) {
                        handleFileFolderConflict(client, config, localRoot, child, childRel,
                                remoteEntry, depth, run);
                    } else {
                        if (remoteEntry == null && !isDownloadMode(config)) safeMkdirs(client, childRel, run);
                        syncDir(client, config, localRoot, childRel, depth + 1, run);
                    }
                } else {
                    if (child.length() > SyncSupport.MAX_FILE_BYTES) {
                        run.errors++;
                        log(run, "error", "error", childRel, "Local file exceeds the 512 MB sync limit; skipped");
                        continue;
                    }
                    if (remoteEntry == null) {
                        handleLocalOnly(client, config, child, childRel, run);
                    } else if (remoteEntry.dir) {
                        handleFileFolderConflict(client, config, localRoot, child, childRel,
                                remoteEntry, depth, run);
                    } else {
                        handleCommonFile(client, config, child, childRel, remoteEntry, run);
                    }
                }
            }
        }

        for (WebDavSyncClient.RemoteEntry entry : remoteMap.values()) {
            if (shouldStop(run)) return;
            if (limitReached(run, relative)) return;
            String childRel = SyncSupport.joinRelative(relative, entry.name);
            if (depth >= SyncSupport.MAX_DEPTH) {
                log(run, "warn", "scan", childRel, "Folder depth limit reached; skipped");
                run.filesSkipped++;
                continue;
            }
            File localChild = PathGuard.safeResolve(localRoot, childRel);
            if (localChild == null) {
                log(run, "warn", "scan", childRel, "Skipped unsafe local path");
                continue;
            }
            if (entry.dir) {
                if (isDownloadMode(config)) {
                    StorageLayout.ensure(localChild);
                    syncDir(client, config, localRoot, childRel, depth + 1, run);
                } else {
                    run.filesSkipped++;
                    log(run, "info", "skip", childRel, "Remote-only folder skipped in upload mode");
                }
            } else {
                handleRemoteOnly(client, config, localChild, childRel, entry, run);
            }
        }
    }

    private void handleLocalOnly(WebDavSyncClient client, SyncConfig config, File local,
                                 String relative, SyncRun run) {
        String localSig = SyncSupport.localSignature(local);
        SyncState prior = states.get(config.id, relative);
        if (prior != null && SyncSupport.same(localSig, prior.localSig)) {
            putState(run, config, relative, localSig, "", "remote_missing");
            run.filesSkipped++;
            log(run, "info", "skip", relative, "Remote copy is missing; local copy kept");
            return;
        }
        if (!SyncSupport.uploadsLocalOnlyFile(config.mode, false)) {
            run.filesSkipped++;
            log(run, "info", "skip", relative, "Local-only file skipped in download mode");
            return;
        }
        uploadFile(client, config, local, relative, relative, null, local.getName(), run);
    }

    private void handleRemoteOnly(WebDavSyncClient client, SyncConfig config, File local,
                                  String relative, WebDavSyncClient.RemoteEntry remote, SyncRun run) {
        String remoteSig = SyncSupport.remoteSignature(remote);
        SyncState prior = states.get(config.id, relative);
        if (prior != null) {
            putState(run, config, relative, "", remoteSig, "local_missing");
            run.filesSkipped++;
            log(run, "info", "skip", relative, "Local copy is missing; remote copy kept");
            return;
        }
        if (!isDownloadMode(config)) {
            run.filesSkipped++;
            log(run, "info", "skip", relative, "Remote-only file skipped in upload mode");
            return;
        }
        if (remote.size > SyncSupport.MAX_FILE_BYTES) {
            run.errors++;
            log(run, "error", "error", relative, "Remote file exceeds the 512 MB sync limit; skipped");
            return;
        }
        downloadFile(client, config, local, relative, relative, remoteSig, remote.name, run);
    }

    private void handleCommonFile(WebDavSyncClient client, SyncConfig config, File local,
                                  String relative, WebDavSyncClient.RemoteEntry remote, SyncRun run) {
        String localSig = SyncSupport.localSignature(local);
        String remoteSig = SyncSupport.remoteSignature(remote);
        SyncState prior = states.get(config.id, relative);

        if (prior != null) {
            boolean localUnchanged = SyncSupport.same(localSig, prior.localSig);
            boolean remoteUnchanged = SyncSupport.same(remoteSig, prior.remoteSig);
            if (localUnchanged && remoteUnchanged) {
                run.filesSkipped++;
                log(run, "info", "skip", relative, "Already in sync");
                return;
            }
            if (localUnchanged) {
                handleRemoteChanged(client, config, local, relative, remote, localSig, remoteSig, run);
                return;
            }
            if (remoteUnchanged) {
                handleLocalChanged(client, config, local, relative, remote, localSig, remoteSig, run);
                return;
            }
        }
        resolveConflict(client, config, local, relative, remote, localSig, remoteSig, run);
    }

    private void handleRemoteChanged(WebDavSyncClient client, SyncConfig config, File local,
                                     String relative, WebDavSyncClient.RemoteEntry remote,
                                     String localSig, String remoteSig, SyncRun run) {
        log(run, "info", "change", relative, "Remote copy changed");
        if (isUploadOnly(config)) {
            if (SyncConfig.CONFLICT_PREFER_LOCAL.equals(config.conflictPolicy)) {
                uploadFile(client, config, local, relative, relative, null, local.getName(), run);
                return;
            }
            run.conflicts++;
            if (SyncConfig.CONFLICT_PREFER_REMOTE.equals(config.conflictPolicy)) {
                backupLocal(local, relative, run);
                downloadFile(client, config, local, relative, relative, remoteSig, remote.name, run);
                return;
            }
            File conflict = conflictCopy(local);
            if (downloadFile(client, config, conflict, relative,
                    SyncSupport.joinRelative(SyncSupport.parentRelative(relative), conflict.getName()),
                    remoteSig, conflict.getName(), run)) {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_both");
            }
            return;
        }
        backupLocal(local, relative, run);
        downloadFile(client, config, local, relative, relative, remoteSig, remote.name, run);
    }

    private void handleLocalChanged(WebDavSyncClient client, SyncConfig config, File local,
                                    String relative, WebDavSyncClient.RemoteEntry remote,
                                    String localSig, String remoteSig, SyncRun run) {
        log(run, "info", "change", relative, "Local copy changed");
        if (!isUploadOnly(config)) {
            if (SyncConfig.CONFLICT_PREFER_REMOTE.equals(config.conflictPolicy)) {
                backupLocal(local, relative, run);
                downloadFile(client, config, local, relative, relative, remoteSig, remote.name, run);
                return;
            }
            run.conflicts++;
            if (SyncConfig.CONFLICT_KEEP_BOTH.equals(config.conflictPolicy)) {
                File conflict = conflictCopy(local);
                if (downloadFile(client, config, conflict, relative,
                        SyncSupport.joinRelative(SyncSupport.parentRelative(relative), conflict.getName()),
                        remoteSig, conflict.getName(), run)) {
                    putState(run, config, relative, localSig, remoteSig, "conflict_kept_both");
                }
            } else {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_local");
                run.filesSkipped++;
                log(run, "warn", "conflict", relative, "Local copy kept; remote copy unchanged");
            }
            return;
        }
        uploadFile(client, config, local, relative, relative, null, local.getName(), run);
    }

    private void resolveConflict(WebDavSyncClient client, SyncConfig config, File local,
                                 String relative, WebDavSyncClient.RemoteEntry remote,
                                 String localSig, String remoteSig, SyncRun run) {
        run.conflicts++;
        log(run, "warn", "conflict", relative, "Both copies exist and differ");
        if (SyncConfig.CONFLICT_PREFER_LOCAL.equals(config.conflictPolicy)) {
            if (isDownloadMode(config)) {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_local");
                run.filesSkipped++;
                log(run, "warn", "conflict", relative, "Local copy kept in download mode");
            } else {
                uploadFile(client, config, local, relative, relative, null, local.getName(), run);
            }
            return;
        }
        if (SyncConfig.CONFLICT_PREFER_REMOTE.equals(config.conflictPolicy)) {
            if (isUploadOnly(config)) {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_remote");
                run.filesSkipped++;
                log(run, "warn", "conflict", relative, "Remote copy kept in upload mode");
            } else {
                backupLocal(local, relative, run);
                downloadFile(client, config, local, relative, relative, remoteSig, remote.name, run);
            }
            return;
        }
        if (isUploadOnly(config)) {
            String conflictRel = SyncSupport.joinRelative(
                    SyncSupport.parentRelative(relative), SyncSupport.conflictName(remote.name));
            if (uploadFile(client, config, local, conflictRel, conflictRel,
                    "size:" + local.length(), conflictRel, run)) {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_both");
            }
        } else {
            File conflict = conflictCopy(local);
            String conflictRel = SyncSupport.joinRelative(
                    SyncSupport.parentRelative(relative), conflict.getName());
            if (downloadFile(client, config, conflict, relative, conflictRel,
                    remoteSig, conflict.getName(), run)) {
                putState(run, config, relative, localSig, remoteSig, "conflict_kept_both");
            }
        }
    }

    private void handleFileFolderConflict(WebDavSyncClient client, SyncConfig config, File localRoot,
                                          File local, String relative,
                                          WebDavSyncClient.RemoteEntry remote, int depth, SyncRun run) {
        run.conflicts++;
        log(run, "warn", "conflict", relative, "Name conflict between a file and a folder");
        if (remote.dir && local.isFile()) {
            if (SyncConfig.CONFLICT_PREFER_LOCAL.equals(config.conflictPolicy) && !isDownloadMode(config)) {
                String conflictRel = SyncSupport.joinRelative(
                        SyncSupport.parentRelative(relative), SyncSupport.conflictName(local.getName()));
                uploadFile(client, config, local, conflictRel, conflictRel,
                        "size:" + local.length(), conflictRel, run);
                return;
            }
            File renamed = conflictCopy(local);
            if (!local.renameTo(renamed)) {
                noteError(run, relative, new IOException("Could not move conflicting local file"));
                return;
            }
            log(run, "info", "conflict", relative, "Renamed local file to " + renamed.getName());
            File folder = PathGuard.safeResolve(local.getParentFile(), remote.name);
            if (folder == null) {
                noteError(run, relative, new IOException("Invalid conflicting folder name"));
                return;
            }
            StorageLayout.ensure(folder);
            try {
                syncDir(client, config, localRoot, relative, depth + 1, run);
            } catch (Exception e) {
                noteError(run, relative, e);
            }
            return;
        }
        if (!remote.dir && local.isDirectory()) {
            if (!isUploadOnly(config) && !SyncConfig.CONFLICT_PREFER_LOCAL.equals(config.conflictPolicy)) {
                File conflict = new File(local.getParentFile(), SyncSupport.conflictName(remote.name));
                String conflictRel = SyncSupport.joinRelative(
                        SyncSupport.parentRelative(relative), conflict.getName());
                downloadFile(client, config, conflict, relative, conflictRel,
                        SyncSupport.remoteSignature(remote), conflict.getName(), run);
            } else {
                run.filesSkipped++;
                log(run, "info", "skip", relative, "Conflicting remote file skipped; local folder kept");
            }
        }
    }

    private boolean uploadFile(WebDavSyncClient client, SyncConfig config, File local,
                               String remoteRel, String stateRel, String remoteSigOverride,
                               String label, SyncRun run) {
        if (shouldStop(run)) return false;
        if (limitReached(run, remoteRel)) return false;
        try {
            String etag = client.upload(local, remoteRel);
            String remoteSig = remoteSigOverride;
            if (remoteSig == null || remoteSig.isEmpty()) {
                WebDavSyncClient.RemoteEntry after = null;
                try {
                    after = client.stat(remoteRel);
                } catch (Exception ignored) {
                    // Fall back to the PUT ETag or file size when the server does not re-list immediately.
                }
                remoteSig = after != null && !SyncSupport.remoteSignature(after).isEmpty()
                        ? SyncSupport.remoteSignature(after)
                        : (etag.isEmpty() ? "size:" + local.length() : etag);
            }
            putState(run, config, stateRel == null ? remoteRel : stateRel,
                    SyncSupport.localSignature(local), remoteSig, "uploaded");
            run.filesCopied++;
            run.bytesCopied += Math.max(0L, local.length());
            log(run, "info", "upload", remoteRel, "Uploaded " + label);
            store.upsertRun(run);
            return true;
        } catch (Exception e) {
            noteError(run, remoteRel, e);
            return false;
        }
    }

    private boolean downloadFile(WebDavSyncClient client, SyncConfig config, File local,
                                 String remoteRel, String stateRel, String remoteSig,
                                 String label, SyncRun run) {
        if (shouldStop(run)) return false;
        if (limitReached(run, remoteRel)) return false;
        try {
            client.download(remoteRel, local);
            ContentStore.scanFile(app, local);
            String signature = remoteSig;
            if (signature == null || signature.isEmpty()) {
                try {
                    WebDavSyncClient.RemoteEntry after = client.stat(remoteRel);
                    signature = SyncSupport.remoteSignature(after);
                } catch (Exception ignored) {
                    signature = "";
                }
            }
            putState(run, config, stateRel == null ? remoteRel : stateRel,
                    SyncSupport.localSignature(local), signature, "downloaded");
            run.filesCopied++;
            run.bytesCopied += Math.max(0L, local.length());
            log(run, "info", "download", remoteRel, "Downloaded " + label);
            store.upsertRun(run);
            return true;
        } catch (Exception e) {
            noteError(run, remoteRel, e);
            return false;
        }
    }

    private void safeMkdirs(WebDavSyncClient client, String relative, SyncRun run) {
        try {
            client.mkdirs(relative);
            log(run, "info", "mkdir", relative, "Created remote folder");
        } catch (Exception e) {
            noteError(run, relative, e);
        }
    }

    private void backupLocal(File local, String relative, SyncRun run) {
        try {
            String publicRelative = toPublicRelative(local);
            if (publicRelative != null && !publicRelative.isEmpty()) {
                FileVersionStore.get(app).snapshotPublicFile(app, local, publicRelative, "before-sync-download");
            }
        } catch (Exception e) {
            log(run, "warn", "conflict", relative,
                    "Could not snapshot local file before overwrite: " + SyncSupport.safeMessage(e.getMessage()));
        }
    }

    private String toPublicRelative(File file) {
        if (file == null) return null;
        File root = ContentStore.getPublicFilesDir(app);
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) return null;
            String relative = filePath.substring(rootPath.length()).replace(File.separatorChar, '/');
            while (relative.startsWith("/")) relative = relative.substring(1);
            return relative;
        } catch (Exception e) {
            return null;
        }
    }

    private void putState(SyncRun run, SyncConfig config, String relative, String localSig,
                          String remoteSig, String status) {
        if (config == null || relative == null || relative.trim().isEmpty()) return;
        SyncState state = new SyncState();
        state.path = relative;
        state.localSig = localSig == null ? "" : localSig;
        state.remoteSig = remoteSig == null ? "" : remoteSig;
        state.status = status == null ? "" : status;
        state.lastSyncAt = System.currentTimeMillis();
        try {
            states.put(config.id, state);
        } catch (Exception e) {
            log(run, "warn", "state", relative, "Could not save sync baseline");
        }
    }

    private boolean limitReached(SyncRun run, String relative) {
        if (run.filesCopied < SyncSupport.MAX_FILES_PER_RUN) return false;
        if (run.errors == 0) {
            run.errors++;
            log(run, "error", "error", relative, "File limit reached; remaining files skipped");
        }
        return true;
    }

    private boolean shouldStop(SyncRun run) {
        if (Boolean.TRUE.equals(cancelFlags.get(run.id))) {
            run.status = SyncRun.STATUS_CANCELED;
            run.message = "Canceled by user";
            return true;
        }
        if (Boolean.TRUE.equals(pauseFlags.get(run.id))) {
            run.status = SyncRun.STATUS_PAUSED;
            run.message = "Paused by user";
            return true;
        }
        return false;
    }

    private void noteError(SyncRun run, String relative, Exception error) {
        run.errors++;
        log(run, "error", "error", relative, SyncSupport.safeMessage(error.getMessage()));
    }

    private void log(SyncRun run, String level, String action, String path, String message) {
        if (run == null) return;
        store.appendLog(run.id, new SyncLogEntry(level, action, path, message));
    }

    private static boolean isDownloadMode(SyncConfig config) {
        return SyncConfig.MODE_DOWNLOAD.equals(config.mode) || SyncConfig.MODE_TWO_WAY.equals(config.mode);
    }

    private static boolean isUploadOnly(SyncConfig config) {
        return SyncConfig.MODE_UPLOAD.equals(config.mode);
    }

    private static File conflictCopy(File file) {
        File parent = file.getParentFile();
        return new File(parent, SyncSupport.conflictName(file.getName()));
    }
}
