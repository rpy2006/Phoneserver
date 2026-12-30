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
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.modules.photo.PhotoBackupManager;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionUi;
import com.yadaventerprise.phoneserver.data.modules.photo.PhotoBackupStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Configuration and manual run screen for Photo Backup. */
public class PhotoBackupActivity extends AppCompatActivity {

    private PhotoBackupStore store;
    private Switch enabledSwitch, videosSwitch, wifiSwitch;
    private Spinner projectSpinner;
    private EditText folderInput, limitInput;
    private TextView statusText;
    private List<Records.ProjectRecord> projects = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_photo_backup);
        store = PhotoBackupStore.get(getApplicationContext());

        enabledSwitch = findViewById(R.id.switch_photo_enabled);
        videosSwitch = findViewById(R.id.switch_photo_videos);
        wifiSwitch = findViewById(R.id.switch_photo_wifi);
        projectSpinner = findViewById(R.id.photo_project_spinner);
        folderInput = findViewById(R.id.input_photo_folder);
        limitInput = findViewById(R.id.input_photo_limit);
        statusText = findViewById(R.id.photo_status_text);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_photo_save).setOnClickListener(v -> saveConfig());
        findViewById(R.id.button_photo_run).setOnClickListener(v -> runBackup());
        load();
    }

    private void load() {
        new Thread(() -> {
            List<Records.ProjectRecord> loaded;
            try {
                loaded = ProjectStore.list(getApplicationContext());
            } catch (Exception e) {
                loaded = new ArrayList<>();
            }
            final List<Records.ProjectRecord> safeProjects = loaded;
            PhotoBackupStore.PhotoBackupConfig config = store.getConfig();
            int indexed = store.index().size();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                projects = safeProjects;
                List<String> labels = new ArrayList<>();
                labels.add("Select a project…");
                int selected = 0;
                for (int i = 0; i < projects.size(); i++) {
                    Records.ProjectRecord project = projects.get(i);
                    labels.add(project.name);
                    if (project.id.equals(config.projectId)) selected = i + 1;
                }
                projectSpinner.setAdapter(new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_dropdown_item, labels));
                projectSpinner.setSelection(selected);
                enabledSwitch.setChecked(config.enabled);
                videosSwitch.setChecked(config.includeVideos);
                wifiSwitch.setChecked(config.wifiOnly);
                folderInput.setText(config.folderPath);
                limitInput.setText(String.valueOf(config.maxItemsPerRun));
                renderStatus(config, indexed);
            });
        }).start();
    }

    private void renderStatus(PhotoBackupStore.PhotoBackupConfig config, int indexed) {
        boolean permission = PhotoBackupManager.hasMediaPermission(this, config.includeVideos);
        String status = String.format(Locale.US,
                "Indexed: %d items · Backed up total: %d · Media permission: %s\nLast status: %s",
                indexed, config.totalBackedUp, permission ? "granted" : "missing",
                config.lastStatus.isEmpty() ? "never run" : config.lastStatus);
        statusText.setText(status);
    }

    private PhotoBackupStore.PhotoBackupConfig collectConfig() {
        PhotoBackupStore.PhotoBackupConfig config = store.getConfig();
        config.enabled = enabledSwitch.isChecked();
        int position = projectSpinner.getSelectedItemPosition();
        config.projectId = (position > 0 && position <= projects.size())
                ? projects.get(position - 1).id : "";
        String folder = PathGuard.normalizeRelative(folderInput.getText().toString());
        if (folder == null) {
            Toast.makeText(this, "Invalid folder path", Toast.LENGTH_SHORT).show();
            return null;
        }
        config.folderPath = folder.isEmpty() ? "Photo Backup" : folder;
        config.includeVideos = videosSwitch.isChecked();
        config.wifiOnly = wifiSwitch.isChecked();
        try {
            int limit = Integer.parseInt(limitInput.getText().toString().trim());
            if (limit < PhotoBackupStore.MIN_ITEMS_PER_RUN || limit > PhotoBackupStore.MAX_ITEMS_PER_RUN) {
                throw new NumberFormatException();
            }
            config.maxItemsPerRun = limit;
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter a limit between 1 and 500", Toast.LENGTH_SHORT).show();
            return null;
        }
        return config;
    }

    private void saveConfig() {
        PhotoBackupStore.PhotoBackupConfig config = collectConfig();
        if (config == null) return;
        if (config.enabled && config.projectId.isEmpty()) {
            Toast.makeText(this, "Choose a destination project", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            store.saveConfig(config);
            if (config.enabled && !PhotoBackupManager.hasMediaPermission(this, config.includeVideos)) {
                PermissionUi.showFeatureWarning(this, PermissionInventory.ID_PHOTO_BACKUP, this::load);
            }
            Toast.makeText(this, "Photo Backup settings saved", Toast.LENGTH_SHORT).show();
            renderStatus(config, store.index().size());
        } catch (Exception e) {
            Toast.makeText(this, "Could not save settings", Toast.LENGTH_LONG).show();
        }
    }

    private void runBackup() {
        PhotoBackupStore.PhotoBackupConfig config = collectConfig();
        if (config == null) return;
        if (config.projectId.isEmpty()) {
            Toast.makeText(this, "Choose a destination project first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!PhotoBackupManager.hasMediaPermission(this, config.includeVideos)) {
            PermissionUi.showFeatureWarning(this, PermissionInventory.ID_PHOTO_BACKUP, null);
            return;
        }
        try {
            store.saveConfig(config);
        } catch (Exception ignored) {
        }
        statusText.setText("Backing up…");
        findViewById(R.id.button_photo_run).setEnabled(false);
        new Thread(() -> {
            PhotoBackupManager.Result result = PhotoBackupManager.runOnce(getApplicationContext());
            PhotoBackupStore.PhotoBackupConfig updated = store.getConfig();
            int indexed = store.index().size();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                findViewById(R.id.button_photo_run).setEnabled(true);
                renderStatus(updated, indexed);
                Toast.makeText(this, result.error.isEmpty()
                        ? String.format(Locale.US, "%d backed up · %d skipped · %d failed",
                                result.backedUp, result.skipped, result.failed)
                        : result.error, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PermissionChecker.recheck(this);
    }
}
