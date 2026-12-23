package com.yadaventerprise.phoneserver.data.modules.notes;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private notes, config and bounded revision history. */
public final class NotesStore {

    private static volatile NotesStore instance;
    private final File configFile;
    private final File notesFile;
    private final File historyFile;
    private final Object configLock = new Object();
    private final Object notesLock = new Object();
    private final Object historyLock = new Object();

    private NotesStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        configFile = new File(dir, "notes-config.json");
        notesFile = new File(dir, "notes.json");
        historyFile = new File(dir, "notes-history.json");
    }

    public static NotesStore get(Context context) {
        if (instance == null) {
            synchronized (NotesStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new NotesStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public NotesConfig getConfig() {
        synchronized (configLock) {
            try {
                return NotesConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new NotesConfig();
            }
        }
    }

    public void saveConfig(NotesConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<NoteEntry> notes() {
        synchronized (notesLock) {
            List<NoteEntry> out = readNotes();
            out.sort((a, b) -> {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                return Long.compare(b.updatedAt, a.updatedAt);
            });
            return out;
        }
    }

    public NoteEntry find(String id) {
        if (!NotesPolicy.validId(id)) return null;
        synchronized (notesLock) {
            for (NoteEntry note : readNotes()) {
                if (note.id.equals(id)) return note;
            }
            return null;
        }
    }

    /** Returns false when the configured note cap is reached. */
    public boolean save(NoteEntry note, int maxNotes) throws Exception {
        if (note == null || !NotesPolicy.validId(note.id)) return false;
        synchronized (notesLock) {
            List<NoteEntry> notes = readNotes();
            boolean exists = false;
            for (int i = 0; i < notes.size(); i++) {
                if (notes.get(i).id.equals(note.id)) {
                    notes.set(i, note);
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                if (notes.size() >= Math.max(NotesConfig.MIN_NOTES,
                        Math.min(NotesConfig.MAX_NOTES, maxNotes))) return false;
                notes.add(note);
            }
            writeNotes(notes);
            return true;
        }
    }

    public boolean delete(String id) throws Exception {
        if (!NotesPolicy.validId(id)) return false;
        synchronized (notesLock) {
            List<NoteEntry> notes = readNotes();
            boolean removed = notes.removeIf(note -> note.id.equals(id));
            if (removed) writeNotes(notes);
            return removed;
        }
    }

    public void clear() throws Exception {
        synchronized (notesLock) {
            writeNotes(Collections.emptyList());
        }
    }

    public List<NoteRevision> revisions() {
        synchronized (historyLock) {
            List<NoteRevision> out = readHistory();
            out.sort(Comparator.comparingLong((NoteRevision r) -> r.createdAt).reversed());
            return out;
        }
    }

    public NoteRevision findRevision(String id) {
        if (!NotesPolicy.validId(id)) return null;
        synchronized (historyLock) {
            for (NoteRevision revision : readHistory()) {
                if (revision.id.equals(id)) return revision;
            }
            return null;
        }
    }

    public void appendRevision(NoteRevision revision, int maxHistory) throws Exception {
        if (revision == null) return;
        synchronized (historyLock) {
            List<NoteRevision> history = readHistory();
            history.add(revision);
            int cap = Math.max(NotesConfig.MIN_HISTORY,
                    Math.min(NotesConfig.MAX_HISTORY, maxHistory));
            while (history.size() > cap) history.remove(0);
            writeHistory(history);
        }
    }

    public void clearHistory() throws Exception {
        synchronized (historyLock) {
            writeHistory(Collections.emptyList());
        }
    }

    public void clearNoteHistory(String noteId) throws Exception {
        if (!NotesPolicy.validId(noteId)) return;
        synchronized (historyLock) {
            List<NoteRevision> remaining = new ArrayList<>();
            for (NoteRevision revision : readHistory()) {
                if (!noteId.equals(revision.noteId)) remaining.add(revision);
            }
            writeHistory(remaining);
        }
    }

    private List<NoteEntry> readNotes() {
        List<NoteEntry> out = new ArrayList<>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(notesFile);
            for (int i = 0; i < arr.length(); i++) {
                NoteEntry note = NoteEntry.fromJson(arr.optJSONObject(i));
                if (note != null) out.add(note);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void writeNotes(List<NoteEntry> notes) throws Exception {
        JSONArray arr = new JSONArray();
        for (NoteEntry note : notes) arr.put(note.toStoredJson());
        JsonStorage.writeJsonArrayAtomic(notesFile, arr, true);
        SecurityPaths.restrict(notesFile);
    }

    private List<NoteRevision> readHistory() {
        List<NoteRevision> out = new ArrayList<>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(historyFile);
            for (int i = 0; i < arr.length(); i++) {
                NoteRevision revision = NoteRevision.fromJson(arr.optJSONObject(i));
                if (revision != null) out.add(revision);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void writeHistory(List<NoteRevision> history) throws Exception {
        JSONArray arr = new JSONArray();
        for (NoteRevision revision : history) arr.put(revision.toStoredJson());
        JsonStorage.writeJsonArrayAtomic(historyFile, arr, true);
        SecurityPaths.restrict(historyFile);
    }
}
