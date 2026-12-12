package com.yadaventerprise.phoneserver.data.transfer;

import org.json.JSONObject;

public class TransferRecord {
    public static final String TYPE_UPLOAD = "upload";
    public static final String TYPE_DOWNLOAD = "download";
    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_PAUSED = "paused";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_CANCELED = "canceled";

    public String id = "";
    public String type = TYPE_DOWNLOAD;
    public String name = "";
    public String localPath = "";   // absolute path (download dest or staged upload source)
    public String remoteUrl = "";   // for downloads or remote source
    public String mimeType = "";
    public String projectId = "";   // for project upload target
    public String folderPath = "";  // for project upload target
    public String sessionId = "";   // upload session / external id
    public long totalBytes = -1;
    public long transferredBytes = 0;
    public String status = STATUS_QUEUED;
    public String error = "";
    public String checksum = ""; // sha256 when known
    public String expectedChecksum = ""; // optional expected full-file sha256
    public long createdAt;
    public long updatedAt;
    public boolean resumable;

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("id", id); j.put("type", type); j.put("name", name);
        j.put("localPath", localPath); j.put("remoteUrl", remoteUrl); j.put("mimeType", mimeType);
        j.put("projectId", projectId); j.put("folderPath", folderPath); j.put("sessionId", sessionId);
        j.put("totalBytes", totalBytes); j.put("transferredBytes", transferredBytes);
        j.put("status", status); j.put("error", error); j.put("checksum", checksum); j.put("expectedChecksum", expectedChecksum);
        j.put("createdAt", createdAt); j.put("updatedAt", updatedAt); j.put("resumable", resumable);
        return j;
    }

    public static TransferRecord fromJson(JSONObject j) {
        TransferRecord r = new TransferRecord(); if (j == null) return r;
        r.id=j.optString("id",""); r.type=j.optString("type",TYPE_DOWNLOAD); r.name=j.optString("name","");
        r.localPath=j.optString("localPath",""); r.remoteUrl=j.optString("remoteUrl",""); r.mimeType=j.optString("mimeType","");
        r.projectId=j.optString("projectId",""); r.folderPath=j.optString("folderPath",""); r.sessionId=j.optString("sessionId","");
        r.totalBytes=j.optLong("totalBytes",-1); r.transferredBytes=j.optLong("transferredBytes",0);
        r.status=j.optString("status",STATUS_QUEUED); r.error=j.optString("error",""); r.checksum=j.optString("checksum",""); r.expectedChecksum=j.optString("expectedChecksum","");
        r.createdAt=j.optLong("createdAt",0); r.updatedAt=j.optLong("updatedAt",0); r.resumable=j.optBoolean("resumable", false);
        return r;
    }
}
