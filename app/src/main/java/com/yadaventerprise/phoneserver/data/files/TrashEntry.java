package com.yadaventerprise.phoneserver.data.files;

import org.json.JSONObject;

/** Metadata for a file moved into the Recycle Bin. */
public class TrashEntry {
    public static final String SOURCE_PUBLIC = "public";
    public static final String SOURCE_PROJECT = "project";

    public String id = "";
    public String source = SOURCE_PUBLIC;
    public String projectId = ""; // for project files
    public String originalPath = ""; // public relative path or project folder/original name
    public String originalFolder = ""; // project folder
    public String originalName = "";
    public String trashFileName = ""; // stored under trash dir
    public long sizeBytes;
    public String mimeType = "";
    public String checksum = "";
    public long deletedAt;
    public String versionOf = ""; // original file id for project file versions/recycle metadata
    public String fileId = ""; // original project file id
    public String description = "";
    public String tags = "";


    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("id", id);
        j.put("source", source);
        j.put("projectId", projectId == null ? "" : projectId);
        j.put("originalPath", originalPath == null ? "" : originalPath);
        j.put("originalFolder", originalFolder == null ? "" : originalFolder);
        j.put("originalName", originalName == null ? "" : originalName);
        j.put("trashFileName", trashFileName == null ? "" : trashFileName);
        j.put("sizeBytes", sizeBytes);
        j.put("mimeType", mimeType == null ? "" : mimeType);
        j.put("checksum", checksum == null ? "" : checksum);
        j.put("deletedAt", deletedAt);
        j.put("versionOf", versionOf == null ? "" : versionOf);
        j.put("fileId", fileId == null ? "" : fileId);
        j.put("description", description == null ? "" : description);
        j.put("tags", tags == null ? "" : tags);
        return j;
    }

    public static TrashEntry fromJson(JSONObject j) {
        TrashEntry e = new TrashEntry();
        if (j == null) return e;
        e.id = j.optString("id", "");
        e.source = j.optString("source", SOURCE_PUBLIC);
        e.projectId = j.optString("projectId", "");
        e.originalPath = j.optString("originalPath", "");
        e.originalFolder = j.optString("originalFolder", "");
        e.originalName = j.optString("originalName", "");
        e.trashFileName = j.optString("trashFileName", "");
        e.sizeBytes = j.optLong("sizeBytes", 0);
        e.mimeType = j.optString("mimeType", "");
        e.checksum = j.optString("checksum", "");
        e.deletedAt = j.optLong("deletedAt", 0);
        e.versionOf = j.optString("versionOf", "");
        e.fileId = j.optString("fileId", "");
        e.description = j.optString("description", "");
        e.tags = j.optString("tags", "");
        return e;
    }
}
