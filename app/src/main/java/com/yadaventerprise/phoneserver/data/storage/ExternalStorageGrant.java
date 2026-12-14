package com.yadaventerprise.phoneserver.data.storage;

import org.json.JSONObject;

/** A persisted SAF tree grant for one removable storage volume. */
public final class ExternalStorageGrant {

    public String key;
    public String label;
    public String treeUri;

    public ExternalStorageGrant() {
    }

    public ExternalStorageGrant(String key, String label, String treeUri) {
        this.key = key;
        this.label = label;
        this.treeUri = treeUri;
    }

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("key", key == null ? "" : key);
            out.put("label", label == null ? "" : label);
            out.put("treeUri", treeUri == null ? "" : treeUri);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static ExternalStorageGrant fromJson(JSONObject object) {
        if (object == null) return null;
        String key = object.optString("key", "");
        String label = object.optString("label", "");
        String treeUri = object.optString("treeUri", "");
        if (key.isEmpty() || treeUri.isEmpty()) return null;
        return new ExternalStorageGrant(key, label, treeUri);
    }
}
