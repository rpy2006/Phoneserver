package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.notes.NoteEntry;
import com.yadaventerprise.phoneserver.data.modules.notes.NoteRevision;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesConfig;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesService;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local notes manager backed by encrypted JSON storage. */
public class NotesServerActivity extends AppCompatActivity {

    private NotesStore store;
    private Switch enabledSwitch;
    private EditText titleInput, tagsInput, bodyInput, searchInput, noteIdInput;
    private TextView notesText, historyText;
    private String selectedId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes_server);
        store = NotesStore.get(getApplicationContext());
        enabledSwitch = findViewById(R.id.switch_notes_enabled);
        titleInput = findViewById(R.id.input_note_title);
        tagsInput = findViewById(R.id.input_note_tags);
        bodyInput = findViewById(R.id.input_note_body);
        searchInput = findViewById(R.id.input_note_search);
        noteIdInput = findViewById(R.id.input_note_id);
        notesText = findViewById(R.id.notes_list_text);
        historyText = findViewById(R.id.notes_history_text);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_notes_save_config).setOnClickListener(v -> saveConfig());
        findViewById(R.id.button_note_create).setOnClickListener(v -> createNote());
        findViewById(R.id.button_note_update).setOnClickListener(v -> updateNote());
        findViewById(R.id.button_note_delete).setOnClickListener(v -> deleteNote());
        findViewById(R.id.button_note_search).setOnClickListener(v -> load());
        new Thread(this::load).start();
    }

    private void saveConfig() {
        try {
            NotesConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            store.saveConfig(config);
            toast("Notes settings saved");
        } catch (Exception e) { toast("Could not save settings"); }
    }

    private void createNote() {
        String title = titleInput.getText().toString();
        String body = bodyInput.getText().toString();
        String tags = tagsInput.getText().toString();
        new Thread(() -> {
            try {
                NoteEntry entry = NotesService.create(getApplicationContext(), "", title, body, tags, false);
                selectedId = entry.id;
                runOnUiThread(() -> { if (!isFinishing()) { noteIdInput.setText(selectedId); bodyInput.setText(""); toast("Note created"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not create note")); }
        }).start();
    }

    private void updateNote() {
        final String id = noteIdInput.getText().toString().trim();
        if (id.isEmpty()) { toast("Select a note id first"); return; }
        final String title = titleInput.getText().toString();
        final String body = bodyInput.getText().toString();
        final String tags = tagsInput.getText().toString();
        new Thread(() -> {
            try {
                NoteEntry current = store.find(id);
                if (current == null) { runOnUiThread(() -> toast("Note not found")); return; }
                NotesService.update(getApplicationContext(), current, Integer.valueOf(current.revision),
                        title, body.isEmpty() ? null : body, tags, null);
                runOnUiThread(() -> { if (!isFinishing()) toast("Note updated"); });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not update note")); }
        }).start();
    }

    private void deleteNote() {
        final String id = noteIdInput.getText().toString().trim();
        if (id.isEmpty()) { toast("Select a note id first"); return; }
        new Thread(() -> {
            try {
                NotesService.delete(getApplicationContext(), id);
                runOnUiThread(() -> { if (!isFinishing()) { noteIdInput.setText(""); bodyInput.setText(""); toast("Note deleted"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not delete note")); }
        }).start();
    }

    private void load() {
        try {
            NotesConfig config = store.getConfig();
            List<NoteEntry> notes = NotesService.search(store.notes(), searchInput.getText().toString());
            List<NoteRevision> history = store.revisions();
            StringBuilder sb = new StringBuilder();
            if (notes.isEmpty()) sb.append("No notes yet.");
            for (NoteEntry n : notes) {
                sb.append(n.pinned ? "[pinned] " : "").append(n.title.isEmpty() ? "(untitled)" : n.title)
                        .append("\n").append(n.id).append(" · rev ").append(n.revision)
                        .append(" · ").append(fmt(n.updatedAt))
                        .append(n.tags.isEmpty() ? "" : "\n#" + n.tags.replace(",", " #"))
                        .append("\n\n");
            }
            StringBuilder hb = new StringBuilder();
            int shown = 0;
            for (NoteRevision r : history) {
                if (shown++ >= 10) break;
                hb.append(r.title.isEmpty() ? "(untitled)" : r.title).append(" · rev ").append(r.revision)
                        .append(" · ").append(fmt(r.createdAt)).append("\n");
            }
            if (hb.length() == 0) hb.append("No revisions yet.");
            final String body = sb.toString().trim();
            final String h = hb.toString().trim();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                enabledSwitch.setChecked(config.enabled);
                notesText.setText(body);
                historyText.setText(h);
            });
        } catch (Exception ignored) { }
    }

    private static String fmt(long time) {
        if (time <= 0) return "-";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(time));
    }
    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }
}
