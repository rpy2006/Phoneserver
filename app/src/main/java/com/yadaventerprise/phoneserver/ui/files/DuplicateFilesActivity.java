package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.DuplicateFinder;
import com.yadaventerprise.phoneserver.data.files.TrashStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;

public class DuplicateFilesActivity extends AppCompatActivity {

    private TextView summary;
    private TextView emptyText;
    private View scanButton;
    private DuplicateFilesAdapter adapter;
    private int scanToken;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_duplicate_files);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        summary = findViewById(R.id.duplicates_summary);
        emptyText = findViewById(R.id.duplicates_empty);
        scanButton = findViewById(R.id.btn_scan_duplicates);

        RecyclerView recycler = findViewById(R.id.duplicates_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new DuplicateFilesAdapter(new DuplicateFilesAdapter.Listener() {
            @Override public void onOpenEntry(DuplicateFinder.Entry entry) {
                openContainingFolder(entry);
            }

            @Override public void onEntryMenu(View anchor, DuplicateFinder.Entry entry) {
                showEntryMenu(anchor, entry);
            }
        });
        recycler.setAdapter(adapter);

        scanButton.setOnClickListener(v -> scan());
        scan();
    }

    private void scan() {
        final int token = ++scanToken;
        scanButton.setEnabled(false);
        summary.setText("Scanning files…");
        emptyText.setVisibility(View.GONE);
        new Thread(() -> {
            DuplicateFinder.Result result = null;
            String error = null;
            try {
                result = DuplicateFinder.scan(this);
            } catch (Exception e) {
                error = e.getMessage() == null ? "Scan failed" : e.getMessage();
            }
            final DuplicateFinder.Result scanned = result;
            final String message = error;
            runOnUiThread(() -> {
                if (token != scanToken || isFinishing()) return;
                scanButton.setEnabled(true);
                if (message != null) {
                    summary.setText("Scan failed");
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    return;
                }
                render(scanned);
            });
        }, "duplicate-scan").start();
    }

    private void render(DuplicateFinder.Result r) {
        if (r == null) return;
        summary.setText(r.groups.size() + " duplicate groups • " + r.filesScanned + " files scanned • "
                + ServerStats.formatBytes(r.reclaimableBytes) + " reclaimable (not deleted)");
        emptyText.setText("No duplicate files found by SHA-256 content hash.");
        emptyText.setVisibility(r.groups.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.setGroups(r.groups);
    }

    private void openContainingFolder(DuplicateFinder.Entry entry) {
        String path = entry.path == null ? "" : entry.path;
        int slash = path.lastIndexOf('/');
        String folder = slash < 0 ? "" : path.substring(0, slash);
        if ("project".equals(entry.source)) {
            startActivity(new Intent(this, ProjectFilesActivity.class)
                    .putExtra(ProjectFilesActivity.EXTRA_PROJECT_ID, entry.projectId)
                    .putExtra(ProjectFilesActivity.EXTRA_FOLDER, folder));
        } else {
            startActivity(new Intent(this, FilesActivity.class)
                    .putExtra(FilesActivity.EXTRA_PATH, folder));
        }
    }

    private void showEntryMenu(View anchor, DuplicateFinder.Entry entry) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Open containing folder");
        menu.getMenu().add("Move this copy to recycle bin");
        menu.setOnMenuItemClickListener(item -> {
            if ("Open containing folder".contentEquals(item.getTitle())) {
                openContainingFolder(entry);
            } else {
                confirmRecycle(entry);
            }
            return true;
        });
        menu.show();
    }

    private void confirmRecycle(DuplicateFinder.Entry entry) {
        String location = "project".equals(entry.source) ? "project file" : "public file";
        new AlertDialog.Builder(this)
                .setTitle("Move this copy to the recycle bin?")
                .setMessage(entry.path + "\n\nOnly this " + location
                        + " is moved. The other copies stay untouched, and you can restore it from the Recycle Bin.")
                .setPositiveButton("Move to bin", (d, w) -> recycle(entry))
                .setNegativeButton("Keep", null)
                .show();
    }

    private void recycle(DuplicateFinder.Entry entry) {
        new Thread(() -> {
            String message;
            boolean ok = true;
            try {
                if ("project".equals(entry.source)) {
                    TrashStore.get(this).moveProjectFileToTrash(this, entry.projectId, entry.fileId);
                } else {
                    TrashStore.get(this).movePublicPathToTrash(this, entry.path);
                }
                message = "Moved to recycle bin";
            } catch (Exception e) {
                ok = false;
                message = e.getMessage() == null ? "Could not move this copy" : e.getMessage();
            }
            final String text = message;
            final boolean success = ok;
            runOnUiThread(() -> {
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
                if (success) scan();
            });
        }, "duplicate-recycle").start();
    }
}
