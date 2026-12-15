package com.yadaventerprise.phoneserver.data.sync;

import org.json.JSONObject;

/** User-defined sync configuration. Stored in app-private JSON. */
public class SyncConfig {
    public static final String MODE_UPLOAD = "upload";      // local -> remote
    public static final String MODE_DOWNLOAD = "download";  // remote -> local
    public static final String MODE_TWO_WAY = "two_way";

    public static final String CONFLICT_KEEP_BOTH = "keep_both";
    public static final String CONFLICT_PREFER_LOCAL = "prefer_local";
    public static final String CONFLICT_PREFER_REMOTE = "prefer_remote";

    public String id = "";
    public String name = "";
    public String provider = "webdav"; // only webdav for now
    public String remoteUrl = "";      // base WebDAV collection URL
    public String username = "";
    public String password = "";
    public String bearerToken = "";
    public String localPath = "";       // relative under public files root
    public String mode = MODE_UPLOAD;
    public String conflictPolicy = CONFLICT_KEEP_BOTH;
    public boolean enabled = true;
    public long createdAt;
    public long updatedAt;
    public long lastRunAt;
    public String lastStatus = "";
    public String lastError = "";

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("name", name); o.put("provider", provider);
            o.put("remoteUrl", remoteUrl); o.put("username", username); o.put("password", password);
            o.put("bearerToken", bearerToken); o.put("localPath", localPath);
            o.put("mode", mode); o.put("conflictPolicy", conflictPolicy); o.put("enabled", enabled);
            o.put("createdAt", createdAt); o.put("updatedAt", updatedAt);
            o.put("lastRunAt", lastRunAt); o.put("lastStatus", lastStatus); o.put("lastError", lastError);
        } catch (Exception ignored) {}
        return o;
    }

    public static SyncConfig fromJson(JSONObject o) {
        SyncConfig c = new SyncConfig(); if (o == null) return c;
        c.id=o.optString("id",""); c.name=o.optString("name",""); c.provider=o.optString("provider","webdav");
        c.remoteUrl=o.optString("remoteUrl",""); c.username=o.optString("username",""); c.password=o.optString("password","");
        c.bearerToken=o.optString("bearerToken",""); c.localPath=o.optString("localPath","");
        c.mode=o.optString("mode",MODE_UPLOAD); c.conflictPolicy=o.optString("conflictPolicy",CONFLICT_KEEP_BOTH);
        c.enabled=o.optBoolean("enabled", true);
        c.createdAt=o.optLong("createdAt",0); c.updatedAt=o.optLong("updatedAt",0);
        c.lastRunAt=o.optLong("lastRunAt",0); c.lastStatus=o.optString("lastStatus",""); c.lastError=o.optString("lastError","");
        return c;
    }
}
