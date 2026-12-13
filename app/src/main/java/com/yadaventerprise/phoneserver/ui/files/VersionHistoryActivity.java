package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.FileVersion;
import com.yadaventerprise.phoneserver.data.files.FileVersionStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.util.FileTypeUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Version history for project files and public files. Public entries are keyed
 * by their path relative to the shared folder; project entries by file id.
 */
public class VersionHistoryActivity extends AppCompatActivity implements VersionHistoryAdapter.Listener {
    public static final String EXTRA_PROJECT_ID = "project_id";
    public static final String EXTRA_FILE_ID = "file_id";
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_FILE_NAME = "file_name";

    private String projectId;
    private String fileId;
    private String publicPath;
    private String displayName;
    private final List<FileVersion> items = new ArrayList<FileVersion>();
    private VersionHistoryAdapter adapter;
    private TextView empty;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_version_history);
        projectId = getIntent().getStringExtra(EXTRA_PROJECT_ID);
        fileId = getIntent().getStringExtra(EXTRA_FILE_ID);
        publicPath = getIntent().getStringExtra(EXTRA_PATH);
        displayName = getIntent().getStringExtra(EXTRA_FILE_NAME);
        if (displayName == null && publicPath != null) {
            int slash = publicPath.lastIndexOf('/');
            displayName = slash >= 0 ? publicPath.substring(slash + 1) : publicPath;
        }
        ((TextView) findViewById(R.id.version_title)).setText("Version history");
        ((TextView) findViewById(R.id.version_subtitle)).setText(displayName == null ? "" : displayName);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        empty = findViewById(R.id.version_empty);
        empty.setText(isPublic()
                ? "No previous versions yet. A version is saved whenever this file is overwritten or restored."
                : "No previous versions yet. Versions are saved automatically when a file is replaced.");
        RecyclerView rv = findViewById(R.id.recycler_versions);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new VersionHistoryAdapter(items, this);
        rv.setAdapter(adapter);
        refresh();
    }

    private boolean isPublic() {
        return publicPath != null && !publicPath.isEmpty();
    }

    private void refresh() {
        items.clear();
        if (isPublic()) {
            items.addAll(FileVersionStore.get(this).listPublicVersions(publicPath));
        } else if (projectId != null && fileId != null) {
            items.addAll(FileVersionStore.get(this).listProjectVersions(projectId, fileId));
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(items.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    @Override public void onRestore(FileVersion v) {
        new AlertDialog.Builder(this).setTitle("Restore this version?")
                .setMessage("The current file will be saved as a version before restoring.")
                .setPositiveButton("Restore", (d, w) -> run(() -> {
                    if ("public".equals(v.source)) {
                        FileVersionStore.get(this).restorePublicVersion(this, v.id);
                    } else {
                        FileVersionStore.get(this).restoreProjectVersion(this, v.id);
                    }
                    return "Version restored";
                }))
                .setNegativeButton("Cancel", null).show();
    }

    @Override public void onDelete(FileVersion v) {
        new AlertDialog.Builder(this).setTitle("Delete version?")
                .setMessage("This permanently deletes the selected version.")
                .setPositiveButton("Delete", (d, w) -> run(() -> {
                    FileVersionStore.get(this).deleteVersion(v.id);
                    return "Version deleted";
                }))
                .setNegativeButton("Cancel", null).show();
    }

    @Override public void onCompare(FileVersion v) {
        new Thread(() -> {
            try {
                final File current = currentContentFile();
                if (current == null || !current.isFile()) {
                    throw new IllegalStateException("The current file is not available");
                }
                runOnUiThread(() -> startActivity(new Intent(this, VersionDiffActivity.class)
                        .putExtra(VersionDiffActivity.EXTRA_VERSION_ID, v.id)
                        .putExtra(VersionDiffActivity.EXTRA_CURRENT_PATH, current.getAbsolutePath())
                        .putExtra(VersionDiffActivity.EXTRA_NAME, displayName)));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "Cannot compare this version" : e.getMessage();
                runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private File currentContentFile() throws Exception {
        if (isPublic()) return ContentStore.resolveSafePath(this, publicPath);
        return FileStore.contentFile(this, FileStore.require(this, projectId, fileId));
    }

    @Override public void onOpen(FileVersion v) {
        new Thread(() -> {
            try {
                File f = FileVersionStore.get(this).contentFile(v.id);
                runOnUiThread(() -> openFile(f, v.originalName, v.mimeType));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "Cannot open version" : e.getMessage();
                runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void openFile(File file, String name, String mime) {
        FileTypeUtils.Kind kind = FileTypeUtils.classify(name);
        try {
            switch (kind) {
                case IMAGE: startActivity(new Intent(this, ImageViewerActivity.class).putExtra(ImageViewerActivity.EXTRA_PATH, file.getAbsolutePath())); return;
                case VIDEO: startActivity(new Intent(this, VideoPlayerActivity.class).putExtra(VideoPlayerActivity.EXTRA_PATH, file.getAbsolutePath())); return;
                case AUDIO: startActivity(new Intent(this, MusicPlayerActivity.class).putExtra(MusicPlayerActivity.EXTRA_PATH, file.getAbsolutePath())); return;
                case TEXT: startActivity(new Intent(this, TextFileViewerActivity.class).putExtra(TextFileViewerActivity.EXTRA_PATH, file.getAbsolutePath())); return;
                case MARKDOWN:
                case CSV:
                case DOCUMENT:
                    startActivity(new Intent(this, DocumentViewerActivity.class)
                            .putExtra(DocumentViewerActivity.EXTRA_PATH, file.getAbsolutePath())
                            .putExtra(DocumentViewerActivity.EXTRA_NAME, name));
                    return;
                case PDF: startActivity(new Intent(this, PdfViewerActivity.class).putExtra(PdfViewerActivity.EXTRA_PATH, file.getAbsolutePath())); return;
                default:
                    android.net.Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    intent.setDataAndType(uri, mime == null ? FileTypeUtils.guessMime(name) : mime);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(intent, "Open version"));
            }
        } catch (Exception e) { Toast.makeText(this, "Cannot open version: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private interface Action { String run() throws Exception; }
    private void run(final Action action) {
        new Thread(() -> {
            String msg; boolean ok=true;
            try { msg = action.run(); } catch (Exception e) { ok=false; msg=e.getMessage()==null?"Action failed":e.getMessage(); }
            final String fmsg=msg; final boolean fok=ok;
            runOnUiThread(() -> { Toast.makeText(this,fmsg,Toast.LENGTH_SHORT).show(); if (fok) refresh(); });
        }).start();
    }
}
