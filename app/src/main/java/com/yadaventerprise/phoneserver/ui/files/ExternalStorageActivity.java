package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.ExternalDocumentSource;
import com.yadaventerprise.phoneserver.data.storage.ExternalImportManager;
import com.yadaventerprise.phoneserver.data.storage.ExternalStorageGrant;
import com.yadaventerprise.phoneserver.data.storage.ExternalStorageGrantStore;
import com.yadaventerprise.phoneserver.data.storage.ExternalStreamProbe;
import com.yadaventerprise.phoneserver.model.ExternalEntry;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Stack;

/**
 * Browse removable SD cards and USB OTG drives through SAF, then copy selected
 * items into the already-served public file store.
 */
public class ExternalStorageActivity extends AppCompatActivity {

    public static final String EXTRA_DEST_FOLDER = "dest_folder";

    private final ActivityResultLauncher<Intent> grantLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() != RESULT_OK || data == null || data.getData() == null) {
                    Toast.makeText(this, "External storage access was not granted", Toast.LENGTH_SHORT).show();
                    return;
                }
                persistGrant(data.getData(), data.getFlags());
            });

    private ExternalStorageGrantStore grantStore;
    private LinearLayout volumeContainer;
    private LinearLayout savedContainer;
    private TextView savedTitle;
    private TextView destinationText;
    private TextView selectedVolumeText;
    private TextView externalPathText;
    private View browserSection;
    private TextView externalEmpty;

    private final List<ExternalEntry> entries = new ArrayList<>();
    private ExternalStorageAdapter adapter;
    private final Map<String, StorageVolume> volumesByKey = new HashMap<>();
    private final Set<String> discoveredKeys = new HashSet<>();
    private final Stack<ExternalEntry> folderStack = new Stack<>();

    private String destinationFolder = "";
    private ExternalStorageGrant currentGrant;
    private ExternalEntry currentFolder;
    private String rootDocumentId;
    private String lastImportedPath;
    private String pendingKey;
    private String pendingLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_external_storage);

        grantStore = ExternalStorageGrantStore.forContext(this);
        volumeContainer = findViewById(R.id.volume_container);
        savedContainer = findViewById(R.id.saved_container);
        savedTitle = findViewById(R.id.saved_title);
        destinationText = findViewById(R.id.destination_text);
        selectedVolumeText = findViewById(R.id.selected_volume_text);
        externalPathText = findViewById(R.id.external_path_text);
        browserSection = findViewById(R.id.browser_section);
        externalEmpty = findViewById(R.id.external_empty);

        String requested = getIntent().getStringExtra(EXTRA_DEST_FOLDER);
        String normalized = PathGuard.normalizeRelative(requested);
        destinationFolder = normalized == null ? "" : normalized;
        updateDestinationText();

        RecyclerView recycler = findViewById(R.id.external_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ExternalStorageAdapter(this, entries, new ExternalStorageAdapter.Listener() {
            @Override
            public void onOpen(ExternalEntry entry) {
                openEntry(entry);
            }

            @Override
            public void onImport(ExternalEntry entry) {
                confirmImport(Collections.singletonList(entry));
            }
        });
        recycler.setAdapter(adapter);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refreshAll());
        findViewById(R.id.destination_change_button).setOnClickListener(v -> changeDestination());
        findViewById(R.id.external_up_button).setOnClickListener(v -> navigateUp());
        findViewById(R.id.import_all_button).setOnClickListener(v -> confirmImportCurrentFolder());
        findViewById(R.id.check_stream_button).setOnClickListener(v -> checkImportedStream());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    private void refreshAll() {
        renderVolumes();
        renderSavedGrants();
    }

    private void renderVolumes() {
        volumeContainer.removeAllViews();
        volumesByKey.clear();
        discoveredKeys.clear();
        StorageManager manager = (StorageManager) getSystemService(STORAGE_SERVICE);
        List<StorageVolume> volumes;
        try {
            volumes = manager == null ? Collections.emptyList() : manager.getStorageVolumes();
        } catch (Exception e) {
            volumes = Collections.emptyList();
        }
        for (StorageVolume volume : volumes) {
            if (volume == null || !volume.isRemovable() || volume.isEmulated()) continue;
            String label = safeLabel(volume.getDescription(this));
            String key = volumeKey(volume, label);
            volumesByKey.put(key, volume);
            discoveredKeys.add(key);
            ExternalStorageGrant grant = grantStore.get(key);
            boolean granted = grant != null && grantStore.hasPermission(this, grant);
            String state = volume.getState();
            boolean mounted = Environment.MEDIA_MOUNTED.equals(state);
            addVolumeRow(label, key, state, mounted, granted, grant);
        }
        if (volumesByKey.isEmpty()) {
            TextView empty = infoText("No removable SD card or USB drive is mounted. You can still open a saved folder below.");
            volumeContainer.addView(empty);
        }
    }

    private void addVolumeRow(String label, String key, String state, boolean mounted,
                              boolean granted, ExternalStorageGrant grant) {
        LinearLayout row = cardRow();
        TextView title = rowText(label, 15, true, R.color.home_text_primary);
        row.addView(title);
        String status = (state == null || state.isEmpty() ? "State unknown" : "State: " + state)
                + (granted ? " · Access granted" : " · No access yet");
        row.addView(rowText(status, 12, false, R.color.home_text_secondary));
        LinearLayout actions = actionRow();
        TextView primary = actionButton(granted ? "Open" : "Grant access", v -> {
            if (granted && grant != null) openGrant(grant);
            else requestGrant(key, label);
        });
        primary.setEnabled(mounted || granted);
        actions.addView(primary);
        if (granted) {
            actions.addView(actionButton("Forget", v -> {
                grantStore.forget(this, key);
                if (currentGrant != null && key.equals(currentGrant.key)) closeBrowser();
                refreshAll();
                Toast.makeText(this, "Saved access removed", Toast.LENGTH_SHORT).show();
            }));
        }
        row.addView(actions);
        volumeContainer.addView(row);
    }

    private void renderSavedGrants() {
        savedContainer.removeAllViews();
        List<ExternalStorageGrant> grants = grantStore.all();
        List<ExternalStorageGrant> stale = new ArrayList<>();
        for (ExternalStorageGrant grant : grants) {
            if (grant != null && !discoveredKeys.contains(grant.key)) stale.add(grant);
        }
        savedTitle.setVisibility(stale.isEmpty() ? View.GONE : View.VISIBLE);
        for (ExternalStorageGrant grant : stale) {
            LinearLayout row = cardRow();
            row.addView(rowText(safeLabel(grant.label), 14, true, R.color.home_text_primary));
            boolean valid = grantStore.hasPermission(this, grant);
            row.addView(rowText(valid ? "Saved tree access" : "Access revoked by Android",
                    12, false, R.color.home_text_secondary));
            LinearLayout actions = actionRow();
            if (valid) {
                actions.addView(actionButton("Open", v -> openGrant(grant)));
            } else {
                actions.addView(actionButton("Grant again", v -> requestGrant(grant.key, grant.label)));
            }
            actions.addView(actionButton("Forget", v -> {
                grantStore.forget(this, grant.key);
                refreshAll();
            }));
            row.addView(actions);
            savedContainer.addView(row);
        }
    }

    private void requestGrant(String key, String label) {
        if (key == null || key.trim().isEmpty()) {
            Toast.makeText(this, "This drive cannot be identified", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingKey = key;
        pendingLabel = label;
        Intent intent = null;
        StorageVolume volume = volumesByKey.get(key);
        if (volume != null) {
            try {
                intent = volume.createAccessIntent(null);
            } catch (Exception ignored) {
            }
        }
        if (intent == null) intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            grantLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker is available on this device", Toast.LENGTH_LONG).show();
        }
    }

    private void persistGrant(Uri uri, int resultFlags) {
        String key = pendingKey;
        String label = pendingLabel;
        pendingKey = null;
        pendingLabel = null;
        if (key == null) {
            Toast.makeText(this, "Grant request expired; try again", Toast.LENGTH_SHORT).show();
            return;
        }
        int flags = resultFlags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (flags == 0) flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        try {
            getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (SecurityException first) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception second) {
                Toast.makeText(this, "Android did not allow this access to be saved", Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not save external storage access", Toast.LENGTH_LONG).show();
            return;
        }
        if (!grantStore.put(key, label, uri.toString())) {
            Toast.makeText(this, "Could not save external storage access", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Access saved", Toast.LENGTH_SHORT).show();
        refreshAll();
        ExternalStorageGrant saved = grantStore.get(key);
        if (saved != null) openGrant(saved);
    }

    private void openGrant(ExternalStorageGrant grant) {
        if (grant == null) return;
        if (!grantStore.hasPermission(this, grant)) {
            Toast.makeText(this, "Access was revoked; grant this drive again", Toast.LENGTH_LONG).show();
            requestGrant(grant.key, grant.label);
            return;
        }
        try {
            rootDocumentId = ExternalDocumentSource.rootDocumentId(grant.treeUri);
        } catch (Exception e) {
            Toast.makeText(this, "Saved access is no longer valid", Toast.LENGTH_LONG).show();
            grantStore.remove(grant.key);
            refreshAll();
            return;
        }
        currentGrant = grant;
        folderStack.clear();
        currentFolder = ExternalDocumentSource.rootEntry(grant.treeUri, grant.label);
        lastImportedPath = null;
        selectedVolumeText.setText(safeLabel(grant.label));
        browserSection.setVisibility(View.VISIBLE);
        updatePathLabel();
        listCurrentFolder();
    }

    private void closeBrowser() {
        currentGrant = null;
        currentFolder = null;
        rootDocumentId = null;
        folderStack.clear();
        entries.clear();
        adapter.notifyDataSetChanged();
        browserSection.setVisibility(View.GONE);
    }

    private void openEntry(ExternalEntry entry) {
        if (currentGrant == null || entry == null) return;
        if (entry.isDir) {
            folderStack.push(currentFolder);
            currentFolder = entry;
            updatePathLabel();
            listCurrentFolder();
        } else {
            confirmImport(Collections.singletonList(entry));
        }
    }

    private void navigateUp() {
        if (currentGrant == null || folderStack.isEmpty()) {
            Toast.makeText(this, "Already at the root of this drive", Toast.LENGTH_SHORT).show();
            return;
        }
        currentFolder = folderStack.pop();
        updatePathLabel();
        listCurrentFolder();
    }

    private void updatePathLabel() {
        StringBuilder label = new StringBuilder("Root");
        for (ExternalEntry ancestor : folderStack) {
            appendPathPart(label, ancestor);
        }
        appendPathPart(label, currentFolder);
        externalPathText.setText(label.toString());
    }

    private void appendPathPart(StringBuilder label, ExternalEntry entry) {
        if (entry == null || entry.documentId == null) return;
        if (rootDocumentId != null && rootDocumentId.equals(entry.documentId)) return;
        if (entry.name != null && !entry.name.isEmpty()) label.append(" / ").append(entry.name);
    }

    private void listCurrentFolder() {
        if (currentGrant == null || currentFolder == null) return;
        entries.clear();
        adapter.notifyDataSetChanged();
        externalEmpty.setVisibility(View.GONE);
        updatePathLabel();
        externalPathText.append("  ·  Loading…");
        final String treeUri = currentGrant.treeUri;
        final String parentId = currentFolder.documentId;
        new Thread(() -> {
            final List<ExternalEntry> found = new ArrayList<>();
            String listingError = null;
            try {
                found.addAll(ExternalDocumentSource.list(this, treeUri, parentId));
            } catch (Exception e) {
                listingError = e.getMessage() == null ? "Could not read this folder" : e.getMessage();
            }
            final String error = listingError;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (error != null) {
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                }
                entries.clear();
                entries.addAll(found);
                adapter.notifyDataSetChanged();
                externalEmpty.setVisibility(entries.isEmpty() && error == null ? View.VISIBLE : View.GONE);
                updatePathLabel();
            });
        }, "external-list").start();
    }

    private void confirmImport(List<ExternalEntry> selected) {
        if (currentGrant == null || selected == null || selected.isEmpty()) return;
        String what = selected.size() == 1 ? selected.get(0).name : selected.size() + " items";
        new AlertDialog.Builder(this)
                .setTitle("Import to PhoneServer?")
                .setMessage("Copy " + what + " into /files/" + destinationFolder
                        + ". Existing files are saved to version history first.")
                .setPositiveButton("Import", (d, w) -> runImport(selected))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmImportCurrentFolder() {
        if (currentGrant == null || currentFolder == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Import this folder?")
                .setMessage("Copy “" + safeLabel(currentFolder.name) + "” and all its subfolders into /files/"
                        + destinationFolder + ". Imports are capped at "
                        + (ExternalImportManager.MAX_FILE_BYTES / (1024 * 1024)) + " MB per file.")
                .setPositiveButton("Import folder", (d, w) -> runImport(Collections.singletonList(currentFolder)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runImport(List<ExternalEntry> selected) {
        if (currentGrant == null) return;
        final String treeUri = currentGrant.treeUri;
        Toast.makeText(this, "Importing…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ExternalImportManager.Result result = ExternalImportManager.importEntries(
                    this, treeUri, selected, destinationFolder);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                Toast.makeText(this, result.summary(), Toast.LENGTH_LONG).show();
                if (result.lastRelativePath != null) lastImportedPath = result.lastRelativePath;
                if (!result.errors.isEmpty()) {
                    StringBuilder errors = new StringBuilder();
                    for (int i = 0; i < result.errors.size() && i < 8; i++) {
                        if (errors.length() > 0) errors.append('\n');
                        errors.append("• ").append(result.errors.get(i));
                    }
                    if (result.errors.size() > 8) errors.append("\n… and more");
                    new AlertDialog.Builder(this)
                            .setTitle("Some items were skipped")
                            .setMessage(errors.toString())
                            .setPositiveButton("OK", null)
                            .show();
                }
            });
        }, "external-import").start();
    }

    private void changeDestination() {
        EditText input = new EditText(this);
        input.setHint("Public folder, e.g. Pictures/Trip");
        input.setText(destinationFolder);
        new AlertDialog.Builder(this)
                .setTitle("Import destination")
                .setMessage("Relative to the served /files/ root.")
                .setView(input)
                .setPositiveButton("Use", (d, w) -> {
                    String raw = input.getText().toString();
                    String normalized = PathGuard.normalizeRelative(raw);
                    if (normalized == null) {
                        Toast.makeText(this, "Invalid folder path", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    destinationFolder = normalized;
                    updateDestinationText();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void updateDestinationText() {
        destinationText.setText("/files/" + destinationFolder);
    }

    private void checkImportedStream() {
        final String path = lastImportedPath;
        if (path == null) {
            Toast.makeText(this, "Import a file first, then check its stream", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            ExternalStreamProbe.Result result = ExternalStreamProbe.probe(this, path);
            runOnUiThread(() -> {
                if (!isFinishing()) Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
            });
        }, "external-stream-check").start();
    }

    private LinearLayout cardRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_home_card);
        row.setPadding(14, 12, 14, 12);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = 8;
        row.setLayoutParams(params);
        return row;
    }

    private LinearLayout actionRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private TextView rowText(String text, int size, boolean bold, int colorRes) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(ContextCompat.getColor(this, colorRes));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return view;
    }

    private TextView actionButton(String text, View.OnClickListener listener) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13);
        view.setTextColor(ContextCompat.getColor(this, R.color.home_accent));
        view.setBackgroundResource(R.drawable.bg_pill_light);
        view.setPadding(20, 10, 20, 10);
        view.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = 8;
        view.setLayoutParams(params);
        return view;
    }

    private TextView infoText(String message) {
        TextView view = new TextView(this);
        view.setText(message);
        view.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
        view.setTextSize(12);
        view.setPadding(4, 8, 4, 8);
        return view;
    }

    private static String safeLabel(String label) {
        return label == null || label.trim().isEmpty() ? "External storage" : label.trim();
    }

    private static String volumeKey(StorageVolume volume, String label) {
        String uuid = null;
        try {
            uuid = volume.getUuid();
        } catch (Throwable ignored) {
        }
        if (uuid != null && !uuid.trim().isEmpty()) {
            return "sd-" + uuid.trim().replaceAll("[^A-Za-z0-9_-]", "_");
        }
        return "sd-" + PathGuard.sanitizeFileName(label).replaceAll("[^A-Za-z0-9_-]", "_");
    }
}
