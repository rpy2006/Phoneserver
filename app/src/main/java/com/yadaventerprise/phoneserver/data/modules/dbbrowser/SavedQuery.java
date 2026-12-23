package com.yadaventerprise.phoneserver.data.modules.dbbrowser;

import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

public final class SavedQuery {
    public String id;
    public String projectId = "";
    public String dbName = "";
    public String name = "";
    public String sql = "";
    public boolean readOnly = true;
    public long createdAt;
    public long updatedAt;

    public static SavedQuery create(String projectId, String dbName, String name, String sql, boolean readOnly, long now) {
        SavedQuery q = new SavedQuery();
        q.id = StorageLayout.generateId();
        q.projectId = projectId == null ? "" : projectId.trim();
        q.dbName = dbName == null ? "" : dbName.trim();
        q.name = DbBrowserPolicy.normalizeName(name);
        q.sql = DbBrowserPolicy.normalizeSql(sql);
        q.readOnly = readOnly;
        q.createdAt = now; q.updatedAt = now;
        return q;
    }

    public JSONObject toJson() throws org.json.JSONException {
        return new JSONObject().put("id", id).put("projectId", projectId).put("dbName", dbName)
                .put("name", name).put("sql", sql).put("readOnly", readOnly)
                .put("createdAt", createdAt).put("updatedAt", updatedAt);
    }

    public static SavedQuery fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        if (!DbBrowserPolicy.validId(id)) return null;
        SavedQuery q = new SavedQuery();
        q.id = id;
        q.projectId = json.optString("projectId", "").trim();
        q.dbName = json.optString("dbName", "").trim();
        q.name = DbBrowserPolicy.normalizeName(json.optString("name", ""));
        q.sql = DbBrowserPolicy.normalizeSql(json.optString("sql", ""));
        q.readOnly = json.optBoolean("readOnly", true);
        q.createdAt = json.optLong("createdAt", 0L);
        q.updatedAt = json.optLong("updatedAt", 0L);
        if (q.name.isEmpty() || q.sql.isEmpty()) return null;
        return q;
    }
}
