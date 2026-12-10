package com.yadaventerprise.phoneserver.data.health;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class HealthScore {
    public static final String STATUS_EXCELLENT = "Excellent";
    public static final String STATUS_GOOD = "Good";
    public static final String STATUS_FAIR = "Fair";
    public static final String STATUS_POOR = "Poor";
    public static final String STATUS_CRITICAL = "Critical";

    public long time;
    public int overallScore; // 0-100
    public String status = STATUS_CRITICAL;
    public int availableWeight;
    public int maxWeight = 100;
    public boolean complete;
    public String summary = "";
    public final List<HealthMetric> metrics = new ArrayList<HealthMetric>();
    public final List<String> reasons = new ArrayList<String>();
    public final List<HealthRecommendation> recommendations = new ArrayList<HealthRecommendation>();

    public static String statusFor(int score) {
        if (score >= 90) return STATUS_EXCELLENT;
        if (score >= 75) return STATUS_GOOD;
        if (score >= 55) return STATUS_FAIR;
        if (score >= 35) return STATUS_POOR;
        return STATUS_CRITICAL;
    }

    public static int colorForStatus(String status) {
        if (STATUS_EXCELLENT.equals(status)) return 0xFF2F6A45;
        if (STATUS_GOOD.equals(status)) return 0xFF4E8A5D;
        if (STATUS_FAIR.equals(status)) return 0xFFCC8A2B;
        if (STATUS_POOR.equals(status)) return 0xFFD96C3A;
        return 0xFFC94A4A;
    }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("time", time);
        json.put("overallScore", overallScore);
        json.put("status", status == null ? "" : status);
        json.put("availableWeight", availableWeight);
        json.put("maxWeight", maxWeight);
        json.put("complete", complete);
        json.put("summary", summary == null ? "" : summary);
        JSONArray arr = new JSONArray();
        for (HealthMetric m : metrics) arr.put(m.toJson());
        json.put("metrics", arr);
        JSONArray reasonsArr = new JSONArray();
        for (String r : reasons) reasonsArr.put(r);
        json.put("reasons", reasonsArr);
        JSONArray recs = new JSONArray();
        for (HealthRecommendation r : recommendations) recs.put(r.toJson());
        json.put("recommendations", recs);
        return json;
    }

    public static HealthScore fromJson(JSONObject json) {
        HealthScore s = new HealthScore();
        if (json == null) return s;
        s.time = json.optLong("time", 0);
        s.overallScore = Math.max(0, Math.min(100, json.optInt("overallScore", 0)));
        s.status = json.optString("status", statusFor(s.overallScore));
        s.availableWeight = json.optInt("availableWeight", 0);
        s.maxWeight = json.optInt("maxWeight", 100);
        s.complete = json.optBoolean("complete", false);
        s.summary = json.optString("summary", "");
        JSONArray arr = json.optJSONArray("metrics");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) s.metrics.add(HealthMetric.fromJson(o));
            }
        }
        JSONArray reasonsArr = json.optJSONArray("reasons");
        if (reasonsArr != null) {
            for (int i = 0; i < reasonsArr.length(); i++) s.reasons.add(reasonsArr.optString(i, ""));
        }
        JSONArray recs = json.optJSONArray("recommendations");
        if (recs != null) {
            for (int i = 0; i < recs.length(); i++) {
                JSONObject o = recs.optJSONObject(i);
                if (o != null) s.recommendations.add(HealthRecommendation.fromJson(o));
            }
        }
        return s;
    }

    public HealthMetric metric(String id) {
        if (id == null) return null;
        for (HealthMetric m : metrics) {
            if (id.equals(m.id)) return m;
        }
        return null;
    }
}
