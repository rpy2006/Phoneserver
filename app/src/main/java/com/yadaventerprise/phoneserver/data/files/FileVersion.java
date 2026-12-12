package com.yadaventerprise.phoneserver.data.files;

import org.json.JSONObject;

public class FileVersion {
    public String id = "";
    public String source = "project"; // project|public
    public String projectId = "";
    public String fileId = ""; // project file id or public relative path key
    public String originalName = "";
    public String folderPath = "";
    public String storageName = "";
    public long sizeBytes;
    public String mimeType = "";
    public String checksum = "";
    public long createdAt;
    public String reason = "update";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("id", id); j.put("source", source); j.put("projectId", projectId);
        j.put("fileId", fileId); j.put("originalName", originalName); j.put("folderPath", folderPath);
        j.put("storageName", storageName); j.put("sizeBytes", sizeBytes); j.put("mimeType", mimeType);
        j.put("checksum", checksum); j.put("createdAt", createdAt); j.put("reason", reason);
        return j;
    }
    public static FileVersion fromJson(JSONObject j) {
        FileVersion v = new FileVersion(); if (j == null) return v;
        v.id=j.optString("id",""); v.source=j.optString("source","project"); v.projectId=j.optString("projectId","");
        v.fileId=j.optString("fileId",""); v.originalName=j.optString("originalName",""); v.folderPath=j.optString("folderPath","");
        v.storageName=j.optString("storageName",""); v.sizeBytes=j.optLong("sizeBytes",0); v.mimeType=j.optString("mimeType","");
        v.checksum=j.optString("checksum",""); v.createdAt=j.optLong("createdAt",0); v.reason=j.optString("reason","update");
        return v;
    }
}
