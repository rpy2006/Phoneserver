package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.TrashEntry;
import com.yadaventerprise.phoneserver.data.files.TrashStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class RecycleBinActivity extends AppCompatActivity implements RecycleBinAdapter.Listener {

    private final List<TrashEntry> items = new ArrayList<TrashEntry>();
    private RecycleBinAdapter adapter;
    private TextView emptyText;
    private TextView subtitleText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recycle_bin);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        emptyText = findViewById(R.id.recycle_empty);
        subtitleText = findViewById(R.id.recycle_subtitle);
        RecyclerView rv = findViewById(R.id.recycler_recycle);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new RecycleBinAdapter(items, this);
        rv.setAdapter(adapter);

        findViewById(R.id.btn_empty_bin).setOnClickListener(v -> confirmEmpty());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        items.clear();
        items.addAll(TrashStore.get(this).list());
        adapter.notifyDataSetChanged();
        emptyText.setVisibility(items.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
        subtitleText.setText(items.isEmpty() ? "Deleted files stay here until you restore or remove them." : items.size() + " item(s) in recycle bin");
    }

    @Override
    public void onRestore(TrashEntry entry) {
        new Thread(() -> {
            try {
                final TrashStore.RestoreConflict conflict = TrashStore.get(this).conflictForRestore(this, entry.id);
                runOnUiThread(() -> showRestoreDialog(entry, conflict));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "Could not check restore target" : e.getMessage();
                runOnUiThread(() -> Toast.makeText(RecycleBinActivity.this, msg, Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void showRestoreDialog(TrashEntry entry, TrashStore.RestoreConflict conflict) {
        if (conflict != null && conflict.exists) {
            new AlertDialog.Builder(this)
                    .setTitle("Restore conflict")
                    .setMessage("A file already exists at the original location.\n\n" + conflict.destinationPath + "\n\nChoose how to restore \"" + entry.originalName + "\".")
                    .setPositiveButton("Keep both", (d, w) -> runAction(() -> {
                        TrashStore.get(RecycleBinActivity.this).restore(RecycleBinActivity.this, entry.id, TrashStore.RESTORE_KEEP_BOTH);
                        return "Restored (kept both versions)";
                    }))
                    .setNeutralButton("Replace (keep existing in bin)", (d, w) -> runAction(() -> {
                        TrashStore.get(RecycleBinActivity.this).restore(RecycleBinActivity.this, entry.id, TrashStore.RESTORE_REPLACE);
                        return "Restored (replaced existing file)";
                    }))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Restore file?")
                .setMessage(entry.originalName + " will be restored to its original location.")
                .setPositiveButton("Restore", (d, w) -> runAction(() -> {
                    TrashStore.get(RecycleBinActivity.this).restore(RecycleBinActivity.this, entry.id, TrashStore.RESTORE_KEEP_BOTH);
                    return "Restored";
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onDeleteForever(TrashEntry entry) {
        new AlertDialog.Builder(this)
                .setTitle("Delete permanently?")
                .setMessage("This permanently deletes " + entry.originalName + ". This cannot be undone.")
                .setPositiveButton("Delete permanently", (d, w) -> runAction(() -> {
                    TrashStore.get(RecycleBinActivity.this).deletePermanently(entry.id);
                    return "Deleted permanently";
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmEmpty() {
        if (items.isEmpty()) {
            Toast.makeText(this, "Recycle bin is already empty", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Empty recycle bin?")
                .setMessage("This permanently deletes all items in the recycle bin. This cannot be undone.")
                .setPositiveButton("Empty bin", (d, w) -> runAction(() -> {
                    TrashStore.get(RecycleBinActivity.this).empty();
                    return "Recycle bin emptied";
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private interface Action { String run() throws Exception; }

    private void runAction(final Action action) {
        new Thread(() -> {
            String msg;
            boolean ok = true;
            try {
                msg = action.run();
            } catch (Exception e) {
                ok = false;
                msg = e.getMessage() == null ? "Action failed" : e.getMessage();
            }
            final String fmsg = msg;
            final boolean fok = ok;
            runOnUiThread(() -> {
                Toast.makeText(RecycleBinActivity.this, fmsg, Toast.LENGTH_SHORT).show();
                if (fok) refresh();
            });
        }).start();
    }

    public static String formatDate(long ts) {
        if (ts <= 0) return "";
        return new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault()).format(new Date(ts));
    }
}
