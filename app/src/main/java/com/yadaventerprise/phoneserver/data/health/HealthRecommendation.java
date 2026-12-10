package com.yadaventerprise.phoneserver.data.health;

import org.json.JSONObject;

public class HealthRecommendation {
    public String id = "";
    public String severity = "info"; // critical/warning/info
    public String title = "";
    public String detail = "";
    public String actionLabel = "";
    public String actionTarget = "";

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("severity", severity == null ? "info" : severity);
        json.put("title", title == null ? "" : title);
        json.put("detail", detail == null ? "" : detail);
        json.put("actionLabel", actionLabel == null ? "" : actionLabel);
        json.put("actionTarget", actionTarget == null ? "" : actionTarget);
        return json;
    }

    public static HealthRecommendation fromJson(JSONObject json) {
        HealthRecommendation r = new HealthRecommendation();
        if (json == null) return r;
        r.id = json.optString("id", "");
        r.severity = json.optString("severity", "info");
        r.title = json.optString("title", "");
        r.detail = json.optString("detail", "");
        r.actionLabel = json.optString("actionLabel", "");
        r.actionTarget = json.optString("actionTarget", "");
        return r;
    }
}
