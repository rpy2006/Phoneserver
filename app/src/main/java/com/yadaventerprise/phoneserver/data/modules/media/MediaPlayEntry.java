package com.yadaventerprise.phoneserver.data.modules.media;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** Bounded, redacted play/stream log entry (no IPs, credentials or paths). */
public final class MediaPlayEntry {

    public long time;
    public String fileId = "";
    public String name = "";
    public String projectId = "";
    public int status;
    public boolean range;

    public static MediaPlayEntry create(long time, MediaIndexEntry entry, int status, boolean range) {
        MediaPlayEntry play = new MediaPlayEntry();
        play.time = time;
        play.fileId = entry.fileId;
        play.name = entry.name;
        play.projectId = entry.projectId;
        play.status = status;
        play.range = range;
        return play;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("time", time);
            json.put("fileId", fileId);
            json.put("name", name);
            json.put("projectId", projectId);
            json.put("status", status);
            json.put("range", range);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static MediaPlayEntry fromJson(JSONObject json) {
        if (json == null) return null;
        MediaPlayEntry play = new MediaPlayEntry();
        play.time = json.optLong("time");
        play.fileId = SystemLogSanitizer.sanitize(json.optString("fileId"));
        play.name = SystemLogSanitizer.sanitize(json.optString("name"));
        play.projectId = SystemLogSanitizer.sanitize(json.optString("projectId"));
        play.status = json.optInt("status");
        play.range = json.optBoolean("range");
        return play;
    }
}
