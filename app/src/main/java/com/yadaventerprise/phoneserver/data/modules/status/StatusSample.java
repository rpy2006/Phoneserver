package com.yadaventerprise.phoneserver.data.modules.status;

import org.json.JSONException;
import org.json.JSONObject;

/** One bounded uptime/health observation. */
public class StatusSample {

    public long time;
    public String status = "operational";
    public int healthScore;
    public long requestCount;
    public long errorCount;

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("time", time);
        json.put("status", status);
        json.put("healthScore", healthScore);
        json.put("requestCount", requestCount);
        json.put("errorCount", errorCount);
        return json;
    }

    public static StatusSample fromJson(JSONObject json) {
        if (json == null) return null;
        StatusSample sample = new StatusSample();
        sample.time = json.optLong("time", 0);
        sample.status = StatusPageCollector.normalizeStatus(json.optString("status", ""));
        sample.healthScore = Math.max(0, Math.min(100, json.optInt("healthScore", 0)));
        sample.requestCount = Math.max(0, json.optLong("requestCount", 0));
        sample.errorCount = Math.max(0, json.optLong("errorCount", 0));
        return sample;
    }
}
