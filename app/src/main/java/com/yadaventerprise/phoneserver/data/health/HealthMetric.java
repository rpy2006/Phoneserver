package com.yadaventerprise.phoneserver.data.health;

import org.json.JSONObject;

public class HealthMetric {
    public String id = "";
    public String name = "";
    public int weight;
    public int score; // 0-100 for this category
    public boolean available;
    public String value = "";
    public String detail = "";
    public String recommendation = "";
    public String actionLabel = "";
    public String actionTarget = ""; // activity key

    public int weightedPoints() {
        if (!available) return 0;
        return Math.round((score * weight) / 100f);
    }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("name", name);
        json.put("weight", weight);
        json.put("score", score);
        json.put("available", available);
        json.put("value", value == null ? "" : value);
        json.put("detail", detail == null ? "" : detail);
        json.put("recommendation", recommendation == null ? "" : recommendation);
        json.put("actionLabel", actionLabel == null ? "" : actionLabel);
        json.put("actionTarget", actionTarget == null ? "" : actionTarget);
        json.put("weightedPoints", weightedPoints());
        return json;
    }

    public static HealthMetric fromJson(JSONObject json) {
        HealthMetric m = new HealthMetric();
        if (json == null) return m;
        m.id = json.optString("id", "");
        m.name = json.optString("name", "");
        m.weight = json.optInt("weight", 0);
        m.score = json.optInt("score", 0);
        m.available = json.optBoolean("available", false);
        m.value = json.optString("value", "");
        m.detail = json.optString("detail", "");
        m.recommendation = json.optString("recommendation", "");
        m.actionLabel = json.optString("actionLabel", "");
        m.actionTarget = json.optString("actionTarget", "");
        return m;
    }
}
