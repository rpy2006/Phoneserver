package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Real, sanitized storage-capacity and footprint snapshot (no file names or secrets). */
public class StorageSnapshot {
    public long timestampMillis;
    public String dataRootPath = "";
    public long dataRootTotalBytes = -1;
    public long dataRootFreeBytes = -1;
    public long dataRootUsedBytes = -1;
    public int dataRootUsedPercent = -1;
    public long phoneServerBytes = -1;
    public long appPrivateBytes = -1;
    public long sharedTotalBytes = -1;
    public long sharedFreeBytes = -1;
    public long sharedUsedBytes = -1;
    public boolean fullStorageAccess;
    public int warningThresholdMb = 500;
    public boolean lowStorageWarning;

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("timestampMillis", timestampMillis);
        j.put("dataRootPath", dataRootPath == null ? "" : dataRootPath);
        j.put("dataRootTotalBytes", dataRootTotalBytes);
        j.put("dataRootFreeBytes", dataRootFreeBytes);
        j.put("dataRootUsedBytes", dataRootUsedBytes);
        j.put("dataRootUsedPercent", dataRootUsedPercent);
        j.put("phoneServerBytes", phoneServerBytes);
        j.put("appPrivateBytes", appPrivateBytes);
        j.put("sharedTotalBytes", sharedTotalBytes);
        j.put("sharedFreeBytes", sharedFreeBytes);
        j.put("sharedUsedBytes", sharedUsedBytes);
        j.put("fullStorageAccess", fullStorageAccess);
        j.put("warningThresholdMb", Math.max(10, warningThresholdMb));
        j.put("lowStorageWarning", lowStorageWarning);
        return j;
    }

    public static StorageSnapshot fromJson(JSONObject j) {
        StorageSnapshot s = new StorageSnapshot();
        if (j == null) return s;
        s.timestampMillis = Math.max(0, j.optLong("timestampMillis", 0));
        s.dataRootPath = SystemLogSanitizer.sanitize(j.optString("dataRootPath", ""));
        if (s.dataRootPath.length() > 160) s.dataRootPath = s.dataRootPath.substring(0, 160) + "…";
        s.dataRootTotalBytes = j.optLong("dataRootTotalBytes", -1);
        s.dataRootFreeBytes = j.optLong("dataRootFreeBytes", -1);
        s.dataRootUsedBytes = j.optLong("dataRootUsedBytes", -1);
        s.dataRootUsedPercent = j.optInt("dataRootUsedPercent", -1);
        s.phoneServerBytes = j.optLong("phoneServerBytes", -1);
        s.appPrivateBytes = j.optLong("appPrivateBytes", -1);
        s.sharedTotalBytes = j.optLong("sharedTotalBytes", -1);
        s.sharedFreeBytes = j.optLong("sharedFreeBytes", -1);
        s.sharedUsedBytes = j.optLong("sharedUsedBytes", -1);
        s.fullStorageAccess = j.optBoolean("fullStorageAccess", false);
        s.warningThresholdMb = Math.max(10, j.optInt("warningThresholdMb", 500));
        s.lowStorageWarning = j.optBoolean("lowStorageWarning", false);
        return s;
    }

    public static StorageSnapshot copy(StorageSnapshot src) {
        if (src == null) return new StorageSnapshot();
        try { return fromJson(src.toJson()); } catch (Exception e) { return new StorageSnapshot(); }
    }
}
