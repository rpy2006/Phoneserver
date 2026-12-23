package com.yadaventerprise.phoneserver.data.modules.vault;

import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** Redacted audit record; never carries passphrases, secrets or entry contents. */
public final class VaultAuditEntry {

    public String id;
    public long time;
    public String action;
    public String entryId = "";
    public boolean success;

    public static VaultAuditEntry create(String action, String entryId, boolean success, long time) {
        VaultAuditEntry entry = new VaultAuditEntry();
        entry.id = StorageLayout.generateId();
        entry.time = time;
        entry.action = SystemLogSanitizer.sanitize(action == null ? "" : action)
                .replaceAll("[^a-z_0-9]", "");
        if (entry.action.length() > 48) entry.action = entry.action.substring(0, 48);
        entry.entryId = VaultPolicy.validId(entryId) ? entryId : "";
        entry.success = success;
        return entry;
    }

    public JSONObject toJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("time", time)
                .put("action", action)
                .put("entryId", entryId)
                .put("success", success);
    }

    public static VaultAuditEntry fromJson(JSONObject json) {
        if (json == null) return null;
        VaultAuditEntry entry = new VaultAuditEntry();
        entry.id = json.optString("id", "");
        entry.time = json.optLong("time", 0L);
        entry.action = json.optString("action", "");
        entry.entryId = json.optString("entryId", "");
        entry.success = json.optBoolean("success", false);
        VaultAuditEntry created = VaultAuditEntry.create(entry.action, entry.entryId, entry.success, entry.time);
        if (VaultPolicy.validId(json.optString("id", ""))) created.id = json.optString("id");
        return created;
    }
}
