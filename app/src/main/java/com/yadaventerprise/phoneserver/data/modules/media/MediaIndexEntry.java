package com.yadaventerprise.phoneserver.data.modules.media;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** One indexed playable file from the existing FileStore catalogue. */
public final class MediaIndexEntry {

    public String projectId = "";
    public String fileId = "";
    public String name = "";
    public String mime = "";
    public String category = "";
    public long sizeBytes;
    public String checksum = "";
    public long indexedAt;

    public static MediaIndexEntry create(String projectId, String fileId, String name, String mime,
                                         long sizeBytes, String checksum, long indexedAt) {
        MediaIndexEntry entry = new MediaIndexEntry();
        entry.projectId = MediaServerPolicy.sanitizeId(projectId);
        entry.fileId = MediaServerPolicy.sanitizeId(fileId);
        entry.name = MediaServerPolicy.normalizePlaylistName(name);
        entry.mime = mime;
        entry.category = MediaServerPolicy.categoryFor(mime);
        entry.sizeBytes = Math.max(0, sizeBytes);
        entry.checksum = SystemLogSanitizer.sanitize(checksum == null ? "" : checksum);
        entry.indexedAt = indexedAt;
        return entry;
    }

    public String streamPath() {
        return "/api/v1/modules/media/stream/" + fileId;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("projectId", projectId);
            json.put("fileId", fileId);
            json.put("name", name);
            json.put("mime", mime);
            json.put("category", category);
            json.put("sizeBytes", sizeBytes);
            json.put("checksum", checksum);
            json.put("indexedAt", indexedAt);
            json.put("streamPath", streamPath());
        } catch (Exception ignored) {
        }
        return json;
    }

    public static MediaIndexEntry fromJson(JSONObject json) {
        if (json == null) return null;
        MediaIndexEntry entry = new MediaIndexEntry();
        entry.projectId = MediaServerPolicy.sanitizeId(json.optString("projectId"));
        entry.fileId = MediaServerPolicy.sanitizeId(json.optString("fileId"));
        entry.name = MediaServerPolicy.normalizePlaylistName(json.optString("name"));
        entry.mime = json.optString("mime");
        entry.category = MediaServerPolicy.categoryFor(entry.mime);
        entry.sizeBytes = Math.max(0, json.optLong("sizeBytes"));
        entry.checksum = SystemLogSanitizer.sanitize(json.optString("checksum"));
        entry.indexedAt = json.optLong("indexedAt");
        return entry.fileId.isEmpty() || !MediaServerPolicy.isPlayableMime(entry.mime) ? null : entry;
    }
}
