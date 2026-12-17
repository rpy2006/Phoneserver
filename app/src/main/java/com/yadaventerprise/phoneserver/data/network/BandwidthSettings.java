package com.yadaventerprise.phoneserver.data.network;

import org.json.JSONObject;

/** PhoneServer transfer throttling settings (not system-wide). */
public class BandwidthSettings {
    public boolean enabled;
    /** 0 means unlimited. */
    public int downloadKbps;
    /** 0 means unlimited. */
    public int uploadKbps;

    public BandwidthSettings copy() {
        BandwidthSettings c = new BandwidthSettings();
        c.enabled = enabled;
        c.downloadKbps = downloadKbps;
        c.uploadKbps = uploadKbps;
        return c;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("enabled", enabled);
            json.put("downloadKbps", downloadKbps);
            json.put("uploadKbps", uploadKbps);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static BandwidthSettings fromJson(JSONObject json) {
        BandwidthSettings s = new BandwidthSettings();
        if (json == null) return s;
        s.enabled = json.optBoolean("enabled", false);
        s.downloadKbps = clampKbps(json.optInt("downloadKbps", 0));
        s.uploadKbps = clampKbps(json.optInt("uploadKbps", 0));
        return s;
    }

    public static int clampKbps(int value) {
        if (value < 0) return 0;
        if (value > 1024 * 1024) return 1024 * 1024; // 1 Gbps cap for sanity
        return value;
    }

    public long downloadBytesPerSecond() {
        return enabled && downloadKbps > 0 ? ((long) downloadKbps) * 1024L / 8L : 0L;
    }

    public long uploadBytesPerSecond() {
        return enabled && uploadKbps > 0 ? ((long) uploadKbps) * 1024L / 8L : 0L;
    }
}
