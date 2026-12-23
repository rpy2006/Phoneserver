package com.yadaventerprise.phoneserver.data.modules.notes;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** Notes operations with optimistic concurrency and bounded, encrypted history. */
public final class NotesService {

    public static final String EVENT_NOTES_CHANGED = "notes.changed";

    private NotesService() {
    }

    public static NoteEntry create(Context context, String projectId, String title, String plainBody,
                                   String tags, boolean pinned) throws Exception {
        Context app = context.getApplicationContext();
        NotesStore store = NotesStore.get(app);
        NotesConfig config = store.getConfig();
        requireEnabled(config);
        long now = System.currentTimeMillis();
        NoteEntry entry = NoteEntry.create(StorageLayout.generateId(), projectId, title,
                NotesPolicy.normalizeBody(plainBody, config.maxBodyChars), tags, pinned, now);
        if (!store.save(entry, config.maxNotes)) {
            throw new IllegalStateException("note limit reached");
        }
        notifyChange(app, "Note created");
        return entry;
    }

    /** Throws {@link IllegalStateException} on revision conflict or when the cap is hit. */
    public static NoteEntry update(Context context, NoteEntry current, Integer expectedRevision,
                                   String title, String plainBody, String tags, Boolean pinned)
            throws Exception {
        Context app = context.getApplicationContext();
        NotesStore store = NotesStore.get(app);
        NotesConfig config = store.getConfig();
        requireEnabled(config);
        if (expectedRevision != null && expectedRevision.intValue() != current.revision) {
            throw new IllegalStateException("note revision conflict");
        }
        long now = System.currentTimeMillis();
        store.appendRevision(NoteRevision.snapshot(current, now), config.maxHistory);
        NoteEntry updated = NoteEntry.copy(current);
        if (title != null) updated.title = NotesPolicy.normalizeTitle(title);
        if (plainBody != null) updated.setPlainBody(plainBody, config.maxBodyChars);
        if (tags != null) updated.tags = NotesPolicy.normalizeTags(tags);
        if (pinned != null) updated.pinned = pinned;
        updated.revision = current.revision + 1;
        updated.updatedAt = now;
        if (!store.save(updated, config.maxNotes)) {
            throw new IllegalStateException("note limit reached");
        }
        notifyChange(app, "Note updated");
        return updated;
    }

    public static boolean delete(Context context, String id) throws Exception {
        Context app = context.getApplicationContext();
        NotesStore store = NotesStore.get(app);
        NoteEntry removed = store.find(id);
        if (removed == null) return false;
        boolean deleted = store.delete(id);
        if (deleted) store.clearNoteHistory(id);
        if (deleted) notifyChange(app, "Note deleted");
        return deleted;
    }

    /** Restores a historical snapshot as a new revision (preserving audit history). */
    public static NoteEntry restore(Context context, NoteEntry current, NoteRevision revision)
            throws Exception {
        if (revision == null || !current.id.equals(revision.noteId)) {
            throw new IllegalArgumentException("revision does not belong to this note");
        }
        return update(context, current, null, revision.title,
                com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox.decrypt(revision.encryptedBody),
                revision.tags, revision.pinned);
    }

    public static List<NoteEntry> search(List<NoteEntry> notes, String query) {
        String needle = NotesPolicy.sanitizeQuery(query).toLowerCase(Locale.US);
        if (needle.isEmpty()) return notes;
        List<NoteEntry> out = new ArrayList<>();
        for (NoteEntry note : notes) {
            if (note.title.toLowerCase(Locale.US).contains(needle)
                    || note.tags.toLowerCase(Locale.US).contains(needle)
                    || note.plainBody().toLowerCase(Locale.US).contains(needle)) {
                out.add(note);
            }
        }
        return out;
    }

    public static JSONObject summary(List<NoteEntry> notes) throws Exception {
        JSONObject json = new JSONObject();
        json.put("count", notes.size());
        json.put("pinned", countPinned(notes));
        return json;
    }

    private static int countPinned(List<NoteEntry> notes) {
        int count = 0;
        for (NoteEntry note : notes) if (note.pinned) count++;
        return count;
    }

    private static void requireEnabled(NotesConfig config) {
        if (!config.enabled) throw new IllegalStateException("notes server is disabled");
    }

    private static void notifyChange(Context app, String message) {
        NotificationHub.publish(app, EVENT_NOTES_CHANGED, "Notes Server", message, "info");
    }
}
