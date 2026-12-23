package com.yadaventerprise.phoneserver.data.modules.notes;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

/** A note with its body wrapped by the Keystore-backed {@link ModuleSecretBox}. */
public final class NoteEntry {

    public String id;
    public String projectId = "";
    public String title = "";
    public String encryptedBody = "";
    public String tags = "";
    public boolean pinned;
    public int revision;
    public long createdAt;
    public long updatedAt;

    public static NoteEntry create(String id, String projectId, String title, String plainBody,
                                   String tags, boolean pinned, long nowMillis) {
        NoteEntry entry = new NoteEntry();
        entry.id = id == null || id.isEmpty() ? StorageLayout.generateId() : id;
        entry.projectId = projectId == null ? "" : projectId.trim();
        entry.title = NotesPolicy.normalizeTitle(title);
        entry.tags = NotesPolicy.normalizeTags(tags);
        entry.pinned = pinned;
        entry.revision = 1;
        entry.createdAt = nowMillis;
        entry.updatedAt = nowMillis;
        entry.setPlainBody(plainBody, NotesConfig.MAX_BODY_CHARS);
        return entry;
    }

    public void setPlainBody(String plainBody, int maxChars) {
        encryptedBody = ModuleSecretBox.encrypt(
                NotesPolicy.normalizeBody(plainBody, maxChars));
    }

    public String plainBody() {
        return ModuleSecretBox.decrypt(encryptedBody);
    }

    public JSONObject toStoredJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("projectId", projectId)
                .put("title", title)
                .put("encryptedBody", encryptedBody)
                .put("tags", tags)
                .put("pinned", pinned)
                .put("revision", revision)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt);
    }

    /** API view: decrypted body for the authorized caller, never raw ciphertext. */
    public JSONObject toPublicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("projectId", projectId)
                .put("title", title)
                .put("body", plainBody())
                .put("tags", tags)
                .put("pinned", pinned)
                .put("revision", revision)
                .put("createdAt", createdAt)
                .put("updatedAt", updatedAt);
    }

    public static NoteEntry fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        if (!NotesPolicy.validId(id)) return null;
        NoteEntry entry = new NoteEntry();
        entry.id = id;
        entry.projectId = json.optString("projectId", "");
        entry.title = NotesPolicy.normalizeTitle(json.optString("title", ""));
        entry.encryptedBody = json.optString("encryptedBody", "");
        if (!ModuleSecretBox.isEncrypted(entry.encryptedBody)) return null;
        entry.tags = NotesPolicy.normalizeTags(json.optString("tags", ""));
        entry.pinned = json.optBoolean("pinned", false);
        entry.revision = Math.max(1, json.optInt("revision", 1));
        entry.createdAt = json.optLong("createdAt", 0L);
        entry.updatedAt = json.optLong("updatedAt", 0L);
        return entry;
    }

    public static NoteEntry copy(NoteEntry source) {
        if (source == null) return null;
        NoteEntry entry = new NoteEntry();
        entry.id = source.id;
        entry.projectId = source.projectId;
        entry.title = source.title;
        entry.encryptedBody = source.encryptedBody;
        entry.tags = source.tags;
        entry.pinned = source.pinned;
        entry.revision = source.revision;
        entry.createdAt = source.createdAt;
        entry.updatedAt = source.updatedAt;
        return entry;
    }
}
