package com.yadaventerprise.phoneserver.data.modules.status;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Safe, aggregate status view: no credentials, paths, IPs or raw log lines. */
public class StatusSnapshot {

    public String status = "operational";
    public String reliabilityStatus = "healthy";
    public long generatedAt;
    public int healthScore;
    public boolean serverRunning;
    public boolean httpsRunning;
    public long uptimeMillis;
    public long requestCount;
    public long errorCount;
    public long blockedCount;
    public long averageLatencyMillis;
    public int ramUsedPercent;
    public int storageUsedPercent;
    public int storageFreePercent;
    public int openIncidents;
    public final List<String> warnings = new ArrayList<>();
    public final List<ServiceCheck> services = new ArrayList<>();

    public static class ServiceCheck {
        public final String name;
        public final String status;

        public ServiceCheck(String name, String status) {
            this.name = name;
            this.status = status;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("name", name);
            json.put("status", status);
            return json;
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("status", status);
        json.put("reliabilityStatus", reliabilityStatus);
        json.put("generatedAt", generatedAt);
        json.put("healthScore", healthScore);
        json.put("serverRunning", serverRunning);
        json.put("httpsRunning", httpsRunning);
        json.put("uptimeMillis", uptimeMillis);
        json.put("requestCount", requestCount);
        json.put("errorCount", errorCount);
        json.put("blockedCount", blockedCount);
        json.put("averageLatencyMillis", averageLatencyMillis);
        json.put("ramUsedPercent", ramUsedPercent);
        json.put("storageUsedPercent", storageUsedPercent);
        json.put("storageFreePercent", storageFreePercent);
        json.put("openIncidents", openIncidents);
        JSONArray warningsJson = new JSONArray();
        for (String warning : warnings) warningsJson.put(SystemLogSanitizer.sanitize(warning));
        json.put("warnings", warningsJson);
        JSONArray servicesJson = new JSONArray();
        for (ServiceCheck check : services) servicesJson.put(check.toJson());
        json.put("services", servicesJson);
        return json;
    }
}
