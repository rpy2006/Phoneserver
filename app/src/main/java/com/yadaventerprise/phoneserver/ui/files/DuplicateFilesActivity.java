package com.yadaventerprise.phoneserver.ui.files;

import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.DuplicateFinder;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;

public class DuplicateFilesActivity extends AppCompatActivity {
    private TextView summary;
    private TextView details;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_duplicate_files);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        summary = findViewById(R.id.duplicates_summary);
        details = findViewById(R.id.duplicates_details);
        findViewById(R.id.btn_scan_duplicates).setOnClickListener(v -> scan());
        scan();
    }

    private void scan() {
        summary.setText("Scanning files...");
        details.setText("");
        new Thread(() -> {
            try {
                final DuplicateFinder.Result r = DuplicateFinder.scan(this);
                runOnUiThread(() -> render(r));
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "Scan failed" : e.getMessage();
                runOnUiThread(() -> { summary.setText("Scan failed"); details.setText(msg); Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }

    private void render(DuplicateFinder.Result r) {
        summary.setText(r.groups.size() + " duplicate groups • " + r.filesScanned + " files scanned • " + ServerStats.formatBytes(r.reclaimableBytes) + " reclaimable (not deleted)");
        if (r.groups.isEmpty()) {
            details.setText("No duplicate files found by SHA-256 content hash.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (DuplicateFinder.Group g : r.groups) {
            sb.append("SHA-256: ").append(g.hash).append("\n");
            sb.append("Size: ").append(ServerStats.formatBytes(g.size)).append(" • Copies: ").append(g.entries.size()).append("\n");
            for (DuplicateFinder.Entry e : g.entries) {
                sb.append(" - [").append(e.source).append("] ").append(e.path).append("\n");
            }
            sb.append("\n");
            shown++;
            if (shown >= 100) { sb.append("(Showing first 100 groups)\n"); break; }
        }
        details.setText(sb.toString());
    }
}
