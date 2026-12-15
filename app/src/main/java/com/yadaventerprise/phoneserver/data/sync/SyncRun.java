package com.yadaventerprise.phoneserver.data.sync;

import org.json.JSONObject;

/** One sync execution record/log summary. */
public class SyncRun {
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_PAUSED = "paused";
    public static final String STATUS_CANCELED = "canceled";

    public String id = "";
    public String configId = "";
    public String configName = "";
    public String mode = "";
    public String status = STATUS_RUNNING;
    public String message = "";
    public long startedAt;
    public long endedAt;
    public int filesCopied;
    public int filesSkipped;
    public int conflicts;
    public int errors;
    public long bytesCopied;

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id",id); o.put("configId",configId); o.put("configName",configName); o.put("mode",mode);
            o.put("status",status); o.put("message",message); o.put("startedAt",startedAt); o.put("endedAt",endedAt);
            o.put("filesCopied",filesCopied); o.put("filesSkipped",filesSkipped); o.put("conflicts",conflicts);
            o.put("errors",errors); o.put("bytesCopied",bytesCopied);
        } catch (Exception ignored) {}
        return o;
    }
    public static SyncRun fromJson(JSONObject o) {
        SyncRun r = new SyncRun(); if (o==null) return r;
        r.id=o.optString("id",""); r.configId=o.optString("configId",""); r.configName=o.optString("configName","");
        r.mode=o.optString("mode",""); r.status=o.optString("status",STATUS_RUNNING); r.message=o.optString("message","");
        r.startedAt=o.optLong("startedAt",0); r.endedAt=o.optLong("endedAt",0);
        r.filesCopied=o.optInt("filesCopied",0); r.filesSkipped=o.optInt("filesSkipped",0); r.conflicts=o.optInt("conflicts",0);
        r.errors=o.optInt("errors",0); r.bytesCopied=o.optLong("bytesCopied",0);
        return r;
    }
}
