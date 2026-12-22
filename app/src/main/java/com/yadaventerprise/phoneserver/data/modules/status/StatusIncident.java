package com.yadaventerprise.phoneserver.data.modules.status;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONException;
import org.json.JSONObject;

/** A manually recorded, redacted service incident. */
public class StatusIncident {

    public static final String SEVERITY_INFO = "info";
    public static final String SEVERITY_WARNING = "warning";
    public static final String SEVERITY_CRITICAL = "critical";

    public String id = "";
    public long createdAt;
    public long resolvedAt;
    public String title = "";
    public String detail = "";
    public String severity = SEVERITY_INFO;

    private static String clean(String value, int max) {
        String text = SystemLogSanitizer.sanitize(value == null ? "" : value.trim());
        return text.length() > max ? text.substring(0, max) : text;
    }

    public static StatusIncident create(String id, long createdAt, String title,
                                        String detail, String severity) {
        StatusIncident incident = new StatusIncident();
        incident.id = clean(id, 64);
        incident.createdAt = createdAt;
        incident.title = clean(title, 120);
        incident.detail = clean(detail, 600);
        incident.severity = normalizeSeverity(severity);
        return incident;
    }

    public static String normalizeSeverity(String value) {
        if (SEVERITY_CRITICAL.equalsIgnoreCase(value)) return SEVERITY_CRITICAL;
        if (SEVERITY_WARNING.equalsIgnoreCase(value)) return SEVERITY_WARNING;
        return SEVERITY_INFO;
    }

    public boolean isOpen() {
        return resolvedAt <= 0;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("createdAt", createdAt);
        json.put("resolvedAt", resolvedAt);
        json.put("title", title);
        json.put("detail", detail);
        json.put("severity", severity);
        json.put("status", isOpen() ? "open" : "resolved");
        return json;
    }

    public static StatusIncident fromJson(JSONObject json) {
        if (json == null) return null;
        StatusIncident incident = new StatusIncident();
        incident.id = json.optString("id", "");
        incident.createdAt = json.optLong("createdAt", 0);
        incident.resolvedAt = json.optLong("resolvedAt", 0);
        incident.title = json.optString("title", "");
        incident.detail = json.optString("detail", "");
        incident.severity = normalizeSeverity(json.optString("severity", ""));
        return incident;
    }
}
