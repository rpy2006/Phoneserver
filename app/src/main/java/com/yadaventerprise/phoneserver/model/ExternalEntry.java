package com.yadaventerprise.phoneserver.model;

/** A file or folder listed under a granted SAF tree URI. */
public class ExternalEntry {
    public String documentId;
    public String name;
    public boolean isDir;
    public long size;
    public long modified;

    public ExternalEntry(String documentId, String name, boolean isDir, long size, long modified) {
        this.documentId = documentId;
        this.name = name;
        this.isDir = isDir;
        this.size = size;
        this.modified = modified;
    }
}
