package com.yadaventerprise.phoneserver.data.monitor;

import org.json.JSONObject;

public class ResourceSample {
    public long time;
    public int cpuPercent;
    public float cpuLoad1m;
    public long ramTotalBytes;
    public long ramUsedBytes;
    public long ramAvailableBytes;
    public long appMemoryBytes;
    public int ramPercent;
    public long storageTotalBytes;
    public long storageAvailableBytes;
    public long storageUsedBytes;
    public long phoneServerBytes;
    public int storagePercent;
    public int batteryPercent;
    public boolean charging;
    public float batteryTempC;
    public String thermalStatus;
    public long rxBytes;
    public long txBytes;
    public long rxBps;
    public long txBps;
    public int activeConnections;
    public String networkType;
    public boolean connected;

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("time", time);
        j.put("cpuPercent", cpuPercent);
        j.put("cpuLoad1m", (double) cpuLoad1m);
        j.put("ramTotalBytes", ramTotalBytes);
        j.put("ramUsedBytes", ramUsedBytes);
        j.put("ramAvailableBytes", ramAvailableBytes);
        j.put("appMemoryBytes", appMemoryBytes);
        j.put("ramPercent", ramPercent);
        j.put("storageTotalBytes", storageTotalBytes);
        j.put("storageAvailableBytes", storageAvailableBytes);
        j.put("storageUsedBytes", storageUsedBytes);
        j.put("phoneServerBytes", phoneServerBytes);
        j.put("storagePercent", storagePercent);
        j.put("batteryPercent", batteryPercent);
        j.put("charging", charging);
        j.put("batteryTempC", (double) batteryTempC);
        j.put("thermalStatus", thermalStatus == null ? "" : thermalStatus);
        j.put("rxBytes", rxBytes);
        j.put("txBytes", txBytes);
        j.put("rxBps", rxBps);
        j.put("txBps", txBps);
        j.put("activeConnections", activeConnections);
        j.put("networkType", networkType == null ? "" : networkType);
        j.put("connected", connected);
        return j;
    }

    public static ResourceSample fromJson(JSONObject j) {
        ResourceSample s = new ResourceSample();
        if (j == null) return s;
        s.time = j.optLong("time");
        s.cpuPercent = j.optInt("cpuPercent");
        s.cpuLoad1m = (float) j.optDouble("cpuLoad1m", -1);
        s.ramTotalBytes = j.optLong("ramTotalBytes");
        s.ramUsedBytes = j.optLong("ramUsedBytes");
        s.ramAvailableBytes = j.optLong("ramAvailableBytes");
        s.appMemoryBytes = j.optLong("appMemoryBytes");
        s.ramPercent = j.optInt("ramPercent");
        s.storageTotalBytes = j.optLong("storageTotalBytes");
        s.storageAvailableBytes = j.optLong("storageAvailableBytes");
        s.storageUsedBytes = j.optLong("storageUsedBytes");
        s.phoneServerBytes = j.optLong("phoneServerBytes");
        s.storagePercent = j.optInt("storagePercent");
        s.batteryPercent = j.optInt("batteryPercent", -1);
        s.charging = j.optBoolean("charging");
        s.batteryTempC = (float) j.optDouble("batteryTempC", Float.NaN);
        s.thermalStatus = j.optString("thermalStatus", "");
        s.rxBytes = j.optLong("rxBytes");
        s.txBytes = j.optLong("txBytes");
        s.rxBps = j.optLong("rxBps");
        s.txBps = j.optLong("txBps");
        s.activeConnections = j.optInt("activeConnections", -1);
        s.networkType = j.optString("networkType", "");
        s.connected = j.optBoolean("connected");
        return s;
    }
}
