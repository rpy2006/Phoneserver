package com.yadaventerprise.phoneserver.data.monitor;

import org.json.JSONObject;

/**
 * One real, bounded monitoring sample rendered by the home-screen widget.
 * Rates are bytes/second; unsupported readings are flagged rather than faked.
 */
public final class WidgetMetricSample {

    /** Monotonic SystemClock.elapsedRealtime() in milliseconds (never wall-clock). */
    public long time;
    public boolean ramAvailable;
    public int ramPercent;
    public long ramUsedBytes;
    public long ramTotalBytes;
    public boolean deviceRateSupported;
    public long deviceRxBps;
    public long deviceTxBps;
    public boolean serverRateSupported;
    public long serverUpBps;
    public long serverDownBps;
    public int activeClients;
    public long uptimeMillis;
    public int activeTransfers;
    public String transferSummary = "";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("time", time);
        j.put("ramAvailable", ramAvailable);
        j.put("ramPercent", ramPercent);
        j.put("ramUsedBytes", ramUsedBytes);
        j.put("ramTotalBytes", ramTotalBytes);
        j.put("deviceRateSupported", deviceRateSupported);
        j.put("deviceRxBps", deviceRxBps);
        j.put("deviceTxBps", deviceTxBps);
        j.put("serverRateSupported", serverRateSupported);
        j.put("serverUpBps", serverUpBps);
        j.put("serverDownBps", serverDownBps);
        j.put("activeClients", activeClients);
        j.put("uptimeMillis", uptimeMillis);
        j.put("activeTransfers", activeTransfers);
        j.put("transferSummary", transferSummary == null ? "" : transferSummary);
        return j;
    }

    public static WidgetMetricSample fromJson(JSONObject j) {
        WidgetMetricSample s = new WidgetMetricSample();
        if (j == null) return s;
        s.time = j.optLong("time");
        s.ramAvailable = j.optBoolean("ramAvailable", false);
        s.ramPercent = j.optInt("ramPercent", 0);
        s.ramUsedBytes = j.optLong("ramUsedBytes", 0);
        s.ramTotalBytes = j.optLong("ramTotalBytes", 0);
        s.deviceRateSupported = j.optBoolean("deviceRateSupported", false);
        s.deviceRxBps = Math.max(0, j.optLong("deviceRxBps", 0));
        s.deviceTxBps = Math.max(0, j.optLong("deviceTxBps", 0));
        s.serverRateSupported = j.optBoolean("serverRateSupported", false);
        s.serverUpBps = Math.max(0, j.optLong("serverUpBps", 0));
        s.serverDownBps = Math.max(0, j.optLong("serverDownBps", 0));
        s.activeClients = Math.max(0, j.optInt("activeClients", 0));
        s.uptimeMillis = Math.max(0, j.optLong("uptimeMillis", 0));
        s.activeTransfers = Math.max(0, j.optInt("activeTransfers", 0));
        s.transferSummary = j.optString("transferSummary", "");
        return s;
    }
}
