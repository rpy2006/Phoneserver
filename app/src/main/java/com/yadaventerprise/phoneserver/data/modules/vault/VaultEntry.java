package com.yadaventerprise.phoneserver.data.modules.vault;

import org.json.JSONObject;

/** A vault entry whose secret and private notes are AES-GCM encrypted under the DEK. */
public final class VaultEntry {

    public String id;
    public String projectId = "";
    public String title = "";
    public String username = "";
    public String url = "";
    public String tags = "";
    public String encryptedSecret = "";
    public String encryptedNotes = "";
    public boolean favorite;
    public int revision;
    public long createdAt;
    public long updatedAt;

    public JSONObject toStoredJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("projectId", projectId)
                .put("title", title)
                .put("username", username)
                .put("url", url)
                .put("tags", tags)
                .put("encryptedSecret", encryptedSecret)
                .put("encryptedNotes", encryptedNotes)
                .put("favorite", favorite)
                .put("revision", revision)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt);
    }

    /** Metadata-only API view: ciphertext and plaintext secrets are never exposed. */
    public JSONObject toPublicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("projectId", projectId)
                .put("title", title)
                .put("username", username)
                .put("url", url)
                .put("tags", tags)
                .put("hasSecret", !encryptedSecret.isEmpty())
                .put("hasNotes", !encryptedNotes.isEmpty())
                .put("favorite", favorite)
                .put("revision", revision)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt);
    }

    public static VaultEntry fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        if (!VaultPolicy.validId(id)) return null;
        String secret = json.optString("encryptedSecret", "");
        String notes = json.optString("encryptedNotes", "");
        if (!secret.isEmpty() && !VaultCrypto.isEncrypted(secret)) return null;
        if (!notes.isEmpty() && !VaultCrypto.isEncrypted(notes)) return null;
        VaultEntry entry = new VaultEntry();
        entry.id = id;
        entry.projectId = json.optString("projectId", "");
        entry.title = VaultPolicy.normalizeTitle(json.optString("title", ""));
        entry.username = VaultPolicy.normalizeUsername(json.optString("username", ""));
        entry.url = VaultPolicy.normalizeUrl(json.optString("url", ""));
        entry.tags = VaultPolicy.normalizeTags(json.optString("tags", ""));
        entry.encryptedSecret = secret;
        entry.encryptedNotes = notes;
        entry.favorite = json.optBoolean("favorite", false);
        entry.revision = Math.max(1, json.optInt("revision", 1));
        entry.createdAt = json.optLong("createdAt", 0L);
        entry.updatedAt = json.optLong("updatedAt", 0L);
        return entry;
    }

    public static VaultEntry copy(VaultEntry source) {
        if (source == null) return null;
        VaultEntry entry = new VaultEntry();
        entry.id = source.id;
        entry.projectId = source.projectId;
        entry.title = source.title;
        entry.username = source.username;
        entry.url = source.url;
        entry.tags = source.tags;
        entry.encryptedSecret = source.encryptedSecret;
        entry.encryptedNotes = source.encryptedNotes;
        entry.favorite = source.favorite;
        entry.revision = source.revision;
        entry.createdAt = source.createdAt;
        entry.updatedAt = source.updatedAt;
        return entry;
    }
}
