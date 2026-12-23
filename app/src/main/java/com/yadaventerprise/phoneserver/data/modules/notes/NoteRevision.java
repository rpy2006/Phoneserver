package com.yadaventerprise.phoneserver.data.modules.notes;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

/** Bounded, encrypted snapshot of a note before a change. */
public final class NoteRevision {

    public String id;
    public String noteId;
    public int revision;
    public String title = "";
    public String encryptedBody = "";
    public String tags = "";
    public boolean pinned;
    public long createdAt;

    public static NoteRevision snapshot(NoteEntry note, long nowMillis) {
        NoteRevision revision = new NoteRevision();
        revision.id = StorageLayout.generateId();
        revision.noteId = note.id;
        revision.revision = note.revision;
        revision.title = note.title;
        revision.encryptedBody = note.encryptedBody;
        revision.tags = note.tags;
        revision.pinned = note.pinned;
        revision.createdAt = nowMillis;
        return revision;
    }

    public JSONObject toStoredJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("noteId", noteId)
                .put("revision", revision)
                .put("title", title)
                .put("encryptedBody", encryptedBody)
                .put("tags", tags)
                .put("pinned", pinned)
                .put("createdAt", createdAt);
    }

    public JSONObject toPublicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("noteId", noteId)
                .put("revision", revision)
                .put("title", title)
                .put("body", ModuleSecretBox.decrypt(encryptedBody))
                .put("tags", tags)
                .put("pinned", pinned)
                .put("createdAt", createdAt);
    }

    /** Metadata only (used for compact history listings). */
    public JSONObject toSummaryJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("noteId", noteId)
                .put("revision", revision)
                .put("title", title)
                .put("createdAt", createdAt);
    }

    public static NoteRevision fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        String noteId = json.optString("noteId", "");
        if (!NotesPolicy.validId(id) || !NotesPolicy.validId(noteId)) return null;
        String body = json.optString("encryptedBody", "");
        if (!ModuleSecretBox.isEncrypted(body)) return null;
        NoteRevision revision = new NoteRevision();
        revision.id = id;
        revision.noteId = noteId;
        revision.revision = Math.max(1, json.optInt("revision", 1));
        revision.title = NotesPolicy.normalizeTitle(json.optString("title", ""));
        revision.encryptedBody = body;
        revision.tags = NotesPolicy.normalizeTags(json.optString("tags", ""));
        revision.pinned = json.optBoolean("pinned", false);
        revision.createdAt = json.optLong("createdAt", 0L);
        return revision;
    }
}
