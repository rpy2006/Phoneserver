package com.yadaventerprise.phoneserver.data.system;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class MaintenanceReport {
    public long generatedAt;
    public int tempFilesCount;
    public long tempBytes;
    public int removedFiles;
    public long removedBytes;
    public int jsonFilesChecked;
    public int backupsChecked;
    public int validBackups;
    public int invalidBackups;
    public long logBytes;
    public int expiredShareLinksRemoved;
    public long storageFreeBytes;
    public long storageTotalBytes;
    public int storageUsedPercent;
    public String taskName = "";
    public boolean success = true;
    public String error = "";
    public final List<String> issues = new ArrayList<>();

    public int issueCount() {
        return issues.size();
    }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("generatedAt", generatedAt);
        json.put("tempFilesCount", tempFilesCount);
        json.put("tempBytes", tempBytes);
        json.put("removedFiles", removedFiles);
        json.put("removedBytes", removedBytes);
        json.put("jsonFilesChecked", jsonFilesChecked);
        json.put("backupsChecked", backupsChecked);
        json.put("validBackups", validBackups);
        json.put("invalidBackups", invalidBackups);
        json.put("logBytes", logBytes);
        json.put("expiredShareLinksRemoved", expiredShareLinksRemoved);
        json.put("storageFreeBytes", storageFreeBytes);
        json.put("storageTotalBytes", storageTotalBytes);
        json.put("storageUsedPercent", storageUsedPercent);
        json.put("taskName", taskName == null ? "" : taskName);
        json.put("success", success);
        json.put("error", error == null ? "" : error);
        json.put("issueCount", issueCount());
        JSONArray array = new JSONArray();
        for (String issue : issues) array.put(issue);
        json.put("issues", array);
        return json;
    }
}
