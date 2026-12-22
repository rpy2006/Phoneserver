package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.media.MediaIndexEntry;
import com.yadaventerprise.phoneserver.data.modules.media.MediaIndexer;
import com.yadaventerprise.phoneserver.data.modules.media.MediaPlayEntry;
import com.yadaventerprise.phoneserver.data.modules.media.MediaPlaylist;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerConfig;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerService;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** Index, playlist and signed stream URL screen for the Media Server. */
public class MediaServerActivity extends AppCompatActivity {

    private MediaServerStore store;
    private Switch enabledSwitch;
    private EditText projectInput, playlistNameInput, playlistFileInput, streamFileInput;
    private Spinner playlistsSpinner;
    private TextView indexText, playlistsText, ticketText, historyText;
    private List<MediaPlaylist> playlists = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_media_server);
        store = MediaServerStore.get(getApplicationContext());

        enabledSwitch = findViewById(R.id.switch_media_enabled);
        projectInput = findViewById(R.id.input_media_project);
        playlistNameInput = findViewById(R.id.input_playlist_name);
        playlistFileInput = findViewById(R.id.input_playlist_file);
        streamFileInput = findViewById(R.id.input_stream_file);
        playlistsSpinner = findViewById(R.id.spinner_playlists);
        indexText = findViewById(R.id.media_index_text);
        playlistsText = findViewById(R.id.media_playlists_text);
        ticketText = findViewById(R.id.media_ticket_text);
        historyText = findViewById(R.id.media_history_text);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_media_save).setOnClickListener(v -> saveSettings());
        findViewById(R.id.button_media_scan).setOnClickListener(v -> scan());
        findViewById(R.id.button_playlist_add).setOnClickListener(v -> createPlaylist());
        findViewById(R.id.button_playlist_item).setOnClickListener(v -> addPlaylistItem());
        findViewById(R.id.button_stream_ticket).setOnClickListener(v -> createTicket());
        new Thread(this::load).start();
    }

    private void saveSettings() {
        try {
            MediaServerConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            config.projectId = projectInput.getText().toString().trim();
            store.saveConfig(config);
            toast("Media settings saved");
        } catch (Exception e) {
            toast("Could not save settings");
        }
    }

    private void scan() {
        new Thread(() -> {
            try {
                MediaServerConfig config = store.getConfig();
                JSONObject result = MediaIndexer.scan(getApplicationContext(),
                        config.projectId, config.maxItems);
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        try {
                            toast("Indexed " + result.getInt("indexed") + " media file(s)");
                        } catch (Exception ignored) {
                        }
                    }
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Media scan failed"));
            }
        }).start();
    }

    private void createPlaylist() {
        String name = playlistNameInput.getText().toString().trim();
        if (name.isEmpty()) {
            toast("Playlist name is required");
            return;
        }
        new Thread(() -> {
            try {
                MediaPlaylist playlist = MediaPlaylist.create(StorageLayout.generateId(),
                        System.currentTimeMillis(), name);
                if (!store.savePlaylist(playlist, true)) {
                    runOnUiThread(() -> toast("Playlist limit reached"));
                    return;
                }
                runOnUiThread(() -> {
                    if (!isFinishing()) playlistNameInput.setText("");
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not create playlist"));
            }
        }).start();
    }

    private void addPlaylistItem() {
        int pos = playlistsSpinner.getSelectedItemPosition();
        if (pos < 0 || pos >= playlists.size()) {
            toast("Create and select a playlist first");
            return;
        }
        String fileId = playlistFileInput.getText().toString().trim();
        MediaPlaylist updated = MediaPlaylist.copy(playlists.get(pos));
        if (store.find(fileId) == null || !updated.add(fileId)) {
            toast("Indexed file id is missing or playlist is full");
            return;
        }
        updated.updatedAt = System.currentTimeMillis();
        new Thread(() -> {
            try {
                store.savePlaylist(updated, false);
                runOnUiThread(() -> {
                    if (!isFinishing()) playlistFileInput.setText("");
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not update playlist"));
            }
        }).start();
    }

    private void createTicket() {
        String fileId = streamFileInput.getText().toString().trim();
        new Thread(() -> {
            try {
                JSONObject ticket = MediaServerService.createTicket(
                        getApplicationContext(), fileId, System.currentTimeMillis());
                runOnUiThread(() -> {
                    if (!isFinishing()) ticketText.setText(ticket.optString("url", ""));
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("File is not in the media index"));
            }
        }).start();
    }

    private void load() {
        MediaServerConfig config = store.getConfig();
        List<MediaIndexEntry> index = store.index();
        playlists = store.playlists();
        List<MediaPlayEntry> history = store.history(20);
        List<String> labels = new ArrayList<>();
        for (MediaPlaylist playlist : playlists) labels.add(playlist.name + " (" + playlist.fileIds.size() + ")");
        runOnUiThread(() -> {
            if (isFinishing()) return;
            enabledSwitch.setChecked(config.enabled);
            projectInput.setText(config.projectId);
            playlistsSpinner.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, labels));
            renderIndex(index);
            renderPlaylists();
            renderHistory(history);
        });
    }

    private void renderIndex(List<MediaIndexEntry> index) {
        if (index.isEmpty()) {
            indexText.setText("No media indexed yet. Add audio, video or image files in Files, then scan.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(25, index.size());
        for (int i = 0; i < shown; i++) {
            MediaIndexEntry entry = index.get(i);
            sb.append(entry.category).append(" · ").append(entry.name)
                    .append(" · ").append(entry.fileId)
                    .append(" · ").append(entry.sizeBytes).append(" bytes\n");
        }
        if (index.size() > shown) sb.append("… and ").append(index.size() - shown).append(" more");
        indexText.setText(sb.toString().trim());
    }

    private void renderPlaylists() {
        if (playlists.isEmpty()) {
            playlistsText.setText("No playlists yet.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (MediaPlaylist playlist : playlists) {
            sb.append(playlist.id).append(" · ").append(playlist.name)
                    .append(" · ").append(playlist.fileIds.size()).append(" item(s)\n");
        }
        playlistsText.setText(sb.toString().trim());
    }

    private void renderHistory(List<MediaPlayEntry> history) {
        if (history.isEmpty()) {
            historyText.setText("No streams recorded.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (MediaPlayEntry entry : history) {
            sb.append(format.format(new Date(entry.time))).append(" · ")
                    .append(entry.status).append(entry.range ? " (range)" : "")
                    .append(" · ").append(entry.name).append('\n');
        }
        historyText.setText(sb.toString().trim());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
