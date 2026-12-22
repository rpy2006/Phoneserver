package com.yadaventerprise.phoneserver.data.modules.photo;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.storage.ContentStoreBridge;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Incrementally copies device photos (and optionally videos) into a
 * PhoneServer project using the existing {@link FileStore}, deduplicating by
 * media index and SHA-256 checksum.
 */
public final class PhotoBackupManager {

    public static final long MAX_ITEM_BYTES = 128L * 1024L * 1024L;
    private static final int BUFFER_SIZE = 16384;

    private PhotoBackupManager() {
    }

    public static class Result {
        public int scanned;
        public int backedUp;
        public int skipped;
        public int failed;
        public String error = "";

        public JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("scanned", scanned);
            json.put("backedUp", backedUp);
            json.put("skipped", skipped);
            json.put("failed", failed);
            json.put("error", SystemLogSanitizer.sanitize(error));
            return json;
        }
    }

    private static class Candidate {
        String mediaId;
        String name;
        String mimeType;
        long size;
        long dateModified;
        Uri uri;
    }

    public static boolean hasMediaPermission(Context context, boolean includeVideos) {
        Context app = context.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 33) {
            int images = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_IMAGES);
            if (images != PackageManager.PERMISSION_GRANTED) return false;
            if (includeVideos) {
                int videos = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_VIDEO);
                return videos == PackageManager.PERMISSION_GRANTED;
            }
            return true;
        }
        return ContextCompat.checkSelfPermission(app, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isWifiConnected(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        if (Build.VERSION.SDK_INT >= 23) {
            Network network = cm.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        }
        android.net.NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected() && info.getType() == ConnectivityManager.TYPE_WIFI;
    }

    public static Result runOnce(Context context) {
        Context app = context.getApplicationContext();
        Result result = new Result();
        PhotoBackupStore store = PhotoBackupStore.get(app);
        PhotoBackupStore.PhotoBackupConfig config = store.getConfig();

        String guardError = validateConfig(app, config);
        if (guardError != null) {
            result.error = guardError;
            recordRun(app, store, config, result);
            return result;
        }

        List<Candidate> candidates = queryMedia(app, config.maxItemsPerRun, config.includeVideos);
        result.scanned = candidates.size();
        java.util.Map<String, PhotoBackupStore.BackupEntry> index = store.index();

        for (Candidate candidate : candidates) {
            try {
                PhotoBackupStore.BackupEntry existing = index.get(candidate.mediaId);
                if (existing != null && existing.sizeBytes == candidate.size
                        && existing.dateModified == candidate.dateModified
                        && !existing.fileId.isEmpty()) {
                    try {
                        FileStore.get(app, config.projectId, existing.fileId);
                        result.skipped++;
                        continue;
                    } catch (Exception ignored) {
                        // Stored file is gone; back it up again below.
                    }
                }
                BackupCopy copy = streamAndHash(app, candidate);
                if (copy == null) {
                    result.failed++;
                    continue;
                }
                try {
                    PhotoBackupStore.BackupEntry byChecksum = store.findByChecksum(copy.checksum);
                    if (byChecksum != null && !byChecksum.fileId.isEmpty()) {
                        try {
                            FileStore.get(app, config.projectId, byChecksum.fileId);
                            PhotoBackupStore.BackupEntry entry = entryFor(candidate, byChecksum.fileId, copy.checksum);
                            store.upsertEntry(entry);
                            index.put(entry.mediaId, entry);
                            result.skipped++;
                            continue;
                        } catch (Exception ignored) {
                        }
                    }
                    PhotoBackupStore.BackupEntry fileEntry = findInProjectByChecksum(app, config.projectId, copy.checksum);
                    if (fileEntry != null) {
                        PhotoBackupStore.BackupEntry entry = entryFor(candidate, fileEntry.fileId, copy.checksum);
                        store.upsertEntry(entry);
                        index.put(entry.mediaId, entry);
                        result.skipped++;
                        continue;
                    }
                    try (InputStream in = new FileInputStream(copy.temp)) {
                        com.yadaventerprise.phoneserver.data.database.Records.FileRecord record = FileStore.upload(
                                app, config.projectId, config.folderPath, candidate.name, candidate.mimeType,
                                in, copy.size, "", "photo-backup");
                        PhotoBackupStore.BackupEntry entry = entryFor(candidate, record.id, record.checksum);
                        store.upsertEntry(entry);
                        index.put(entry.mediaId, entry);
                        result.backedUp++;
                    }
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    copy.temp.delete();
                }
            } catch (Exception e) {
                result.failed++;
            }
        }
        recordRun(app, store, config, result);
        return result;
    }

    private static String validateConfig(Context app, PhotoBackupStore.PhotoBackupConfig config) {
        if (!config.enabled) return "Photo Backup is disabled";
        try {
            com.yadaventerprise.phoneserver.data.storage.ProjectStore.require(app, config.projectId);
        } catch (Exception e) {
            return "A valid destination project is required";
        }
        if (config.wifiOnly && !isWifiConnected(app)) return "Wi-Fi is required for photo backup";
        if (!hasMediaPermission(app, config.includeVideos)) return "Media permission is required";
        return null;
    }

    private static void recordRun(Context app, PhotoBackupStore store,
                                  PhotoBackupStore.PhotoBackupConfig config, Result result) {
        config.lastRunAt = System.currentTimeMillis();
        config.lastBackedUpCount = result.backedUp;
        config.totalBackedUp += result.backedUp;
        config.lastStatus = result.error.isEmpty()
                ? "success"
                : "error: " + SystemLogSanitizer.sanitize(result.error);
        try {
            store.saveConfig(config);
        } catch (Exception ignored) {
        }

        boolean ok = result.error.isEmpty() && result.failed == 0;
        String message = result.error.isEmpty()
                ? String.format(Locale.US, "%d backed up, %d already present, %d failed",
                        result.backedUp, result.skipped, result.failed)
                : result.error;
        NotificationHub.publish(app, NotificationHub.EVENT_PHOTO_BACKUP,
                ok ? "Photo backup completed" : "Photo backup needs attention",
                message, ok ? NotificationHubConfig.SEVERITY_INFO : NotificationHubConfig.SEVERITY_WARNING);
    }

    private static List<Candidate> queryMedia(Context app, int maxItems, boolean includeVideos) {
        List<Candidate> out = new ArrayList<>();
        ContentResolver resolver = app.getContentResolver();
        out.addAll(queryBucket(app, resolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, maxItems));
        if (includeVideos) {
            out.addAll(queryBucket(app, resolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, maxItems));
        }
        if (out.size() > maxItems) return new ArrayList<>(out.subList(0, maxItems));
        return out;
    }

    private static List<Candidate> queryBucket(Context app, ContentResolver resolver, Uri uri, int maxItems) {
        List<Candidate> out = new ArrayList<>();
        String[] projection = new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE
        };
        Cursor cursor = null;
        try {
            cursor = resolver.query(uri, projection, null, null,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC LIMIT " + Math.max(1, Math.min(maxItems, 500)));
            if (cursor == null) return out;
            int idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int dateIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);
            while (cursor.moveToNext() && out.size() < maxItems) {
                if (idIdx < 0) break;
                Candidate candidate = new Candidate();
                candidate.mediaId = uri.getLastPathSegment() + ":" + cursor.getString(idIdx);
                candidate.name = nameIdx >= 0 ? cursor.getString(nameIdx) : "";
                if (candidate.name == null || candidate.name.trim().isEmpty()) {
                    candidate.name = "photo-" + cursor.getString(idIdx);
                }
                candidate.size = sizeIdx >= 0 ? cursor.getLong(sizeIdx) : -1;
                candidate.dateModified = dateIdx >= 0 ? cursor.getLong(dateIdx) : 0;
                candidate.mimeType = mimeIdx >= 0 ? cursor.getString(mimeIdx) : "";
                if (candidate.mimeType == null || candidate.mimeType.isEmpty()) candidate.mimeType = "image/jpeg";
                candidate.uri = Uri.withAppendedPath(uri, cursor.getString(idIdx));
                out.add(candidate);
            }
        } catch (Exception ignored) {
            // MediaStore can be unavailable on some devices or for revoked permissions.
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    private static final class BackupCopy {
        final File temp;
        final String checksum;
        final long size;

        BackupCopy(File temp, String checksum, long size) {
            this.temp = temp;
            this.checksum = checksum;
            this.size = size;
        }
    }

    private static BackupCopy streamAndHash(Context app, Candidate candidate) throws Exception {
        if (candidate.size > MAX_ITEM_BYTES) return null;
        File temp = ContentStoreBridge.layout(app).newTempFile("photo");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long written = 0;
        try (InputStream in = app.getContentResolver().openInputStream(candidate.uri);
             OutputStream out = new FileOutputStream(temp)) {
            if (in == null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                return null;
            }
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                written += read;
                if (written > MAX_ITEM_BYTES) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                    return null;
                }
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
            out.flush();
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw e;
        }
        if (written == 0) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            return null;
        }
        return new BackupCopy(temp, hex(digest.digest()), written);
    }

    private static PhotoBackupStore.BackupEntry findInProjectByChecksum(Context app, String projectId, String checksum) {
        try {
            for (com.yadaventerprise.phoneserver.data.database.Records.FileRecord record
                    : FileStore.listAll(app, projectId)) {
                if (checksum.equalsIgnoreCase(record.checksum)) {
                    PhotoBackupStore.BackupEntry entry = new PhotoBackupStore.BackupEntry();
                    entry.fileId = record.id;
                    entry.checksum = record.checksum;
                    return entry;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static PhotoBackupStore.BackupEntry entryFor(Candidate candidate, String fileId, String checksum) {
        PhotoBackupStore.BackupEntry entry = new PhotoBackupStore.BackupEntry();
        entry.mediaId = candidate.mediaId;
        entry.fileId = fileId;
        entry.name = candidate.name;
        entry.mimeType = candidate.mimeType;
        entry.checksum = checksum;
        entry.sizeBytes = candidate.size;
        entry.dateModified = candidate.dateModified;
        entry.backedUpAt = System.currentTimeMillis();
        return entry;
    }

    private static String hex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
