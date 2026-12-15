package com.yadaventerprise.phoneserver.data.sync;

import org.json.JSONObject;

public class SyncLogEntry {
    public long at;
    public String level = "info"; // info,warn,error
    public String action = "";    // upload,download,skip,conflict,mkdir,scan,error
    public String path = "";
    public String message = "";

    public SyncLogEntry() {}
    public SyncLogEntry(String level, String action, String path, String message) {
        this.at = System.currentTimeMillis(); this.level = level; this.action = action;
        this.path = path == null ? "" : path; this.message = message == null ? "" : message;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try { o.put("at",at); o.put("level",level); o.put("action",action); o.put("path",path); o.put("message",message); } catch (Exception ignored) {}
        return o;
    }
    public static SyncLogEntry fromJson(JSONObject o) {
        SyncLogEntry e = new SyncLogEntry(); if (o==null) return e;
        e.at=o.optLong("at",0); e.level=o.optString("level","info"); e.action=o.optString("action",""); e.path=o.optString("path",""); e.message=o.optString("message","");
        return e;
    }
}
