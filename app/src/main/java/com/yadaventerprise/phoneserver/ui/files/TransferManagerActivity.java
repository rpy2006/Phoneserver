package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.transfer.TransferManager;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.data.transfer.TransferStore;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class TransferManagerActivity extends AppCompatActivity implements TransferListAdapter.Listener {
    private final List<TransferRecord> items = new ArrayList<TransferRecord>();
    private TransferListAdapter adapter;
    private TextView empty;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() { @Override public void run() { refresh(); handler.postDelayed(this, 1500); } };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_transfer_manager);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        empty = findViewById(R.id.transfer_empty);
        RecyclerView rv = findViewById(R.id.recycler_transfers);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new TransferListAdapter(items, this);
        rv.setAdapter(adapter);
        findViewById(R.id.btn_new_download).setOnClickListener(v -> showNewDownload());
        android.view.View sync = findViewById(R.id.btn_sync);
        if (sync != null) sync.setOnClickListener(v -> startActivity(new android.content.Intent(this, com.yadaventerprise.phoneserver.ui.sync.SyncConfigActivity.class)));
        refresh();
    }
    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { handler.removeCallbacks(tick); super.onPause(); }

    private void refresh() {
        items.clear(); items.addAll(TransferStore.get(this).list());
        adapter.notifyDataSetChanged();
        empty.setVisibility(items.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void showNewDownload() {
        final EditText input = new EditText(this);
        input.setHint("https://example.com/file.zip");
        int pad = (int)(getResources().getDisplayMetrics().density*20);
        input.setPadding(pad,pad/2,pad,0);
        new AlertDialog.Builder(this).setTitle("New download")
                .setMessage("The file will be downloaded in the background to your PhoneServer downloads folder. Downloads support pause/resume when the server supports HTTP Range.")
                .setView(input)
                .setPositiveButton("Download", (d,w) -> {
                    String url = input.getText().toString().trim();
                    if (url.isEmpty()) { Toast.makeText(this, "URL is required", Toast.LENGTH_SHORT).show(); return; }
                    String name = url.substring(url.lastIndexOf('/')+1);
                    if (name.isEmpty()) name = "download-" + System.currentTimeMillis();
                    File dest = ContentStore.getDownloadsDir(this);
                    TransferManager.get(this).enqueueDownload(url, name, dest);
                    Toast.makeText(this, "Download queued", Toast.LENGTH_SHORT).show();
                    refresh();
                }).setNegativeButton("Cancel", null).show();
    }

    @Override public void onPauseResume(TransferRecord r) {
        if (TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            Toast.makeText(this, "Resumable uploads continue via the upload session/API client.", Toast.LENGTH_LONG).show();
            return;
        }
        if (TransferRecord.STATUS_RUNNING.equals(r.status) || TransferRecord.STATUS_QUEUED.equals(r.status)) {
            TransferManager.get(this).pause(r.id); Toast.makeText(this, "Pausing...", Toast.LENGTH_SHORT).show();
        } else {
            TransferManager.get(this).resume(r.id); Toast.makeText(this, "Resuming...", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }
    @Override public void onCancel(TransferRecord r) {
        new AlertDialog.Builder(this).setTitle("Cancel transfer?")
                .setMessage(TransferRecord.TYPE_UPLOAD.equals(r.type)
                        ? "This marks the upload transfer as canceled. If it uses a resumable upload session, delete that session separately via API."
                        : "This stops the transfer. Partial download data may be removed.")
                .setPositiveButton("Cancel transfer", (d,w) -> { TransferManager.get(this).cancel(r.id); refresh(); })
                .setNegativeButton("Keep", null).show();
    }
    @Override public void onRetry(TransferRecord r) {
        if (TransferRecord.TYPE_UPLOAD.equals(r.type)) {
            Toast.makeText(this, "Uploads are retried by resuming the upload session (send next chunk at reported offset).", Toast.LENGTH_LONG).show();
            return;
        }
        TransferManager.get(this).retry(r.id); Toast.makeText(this, "Retry queued", Toast.LENGTH_SHORT).show(); refresh();
    }
}
