package com.yadaventerprise.phoneserver.ui.files;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.FileVersionStore;
import com.yadaventerprise.phoneserver.util.LineDiff;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Side-by-side-ish line comparison between a stored version and the current
 * file content. Text only, read-only, and bounded in size.
 */
public class VersionDiffActivity extends AppCompatActivity {

    public static final String EXTRA_VERSION_ID = "version_id";
    public static final String EXTRA_CURRENT_PATH = "current_path";
    public static final String EXTRA_NAME = "name";

    private static final long MAX_DIFF_BYTES = 1024L * 1024;
    private static final int BINARY_SNIFF_BYTES = 8000;

    private final List<LineDiff.Line> items = new ArrayList<LineDiff.Line>();
    private VersionDiffAdapter adapter;
    private TextView messageView;
    private TextView subtitleView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_version_diff);

        String versionId = getIntent().getStringExtra(EXTRA_VERSION_ID);
        String currentPath = getIntent().getStringExtra(EXTRA_CURRENT_PATH);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (name == null) name = "file";
        ((TextView) findViewById(R.id.diff_title)).setText("Compare with current");
        subtitleView = findViewById(R.id.diff_subtitle);
        subtitleView.setText(name + " • loading…");
        messageView = findViewById(R.id.diff_message);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());

        RecyclerView recycler = findViewById(R.id.recycler_diff);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new VersionDiffAdapter(items);
        recycler.setAdapter(adapter);

        if (versionId == null || currentPath == null) {
            showMessage("This comparison is missing the version or file to compare.");
            return;
        }
        load(versionId, currentPath, name);
    }

    private void load(final String versionId, final String currentPath, final String name) {
        new Thread(() -> {
            String error = null;
            List<LineDiff.Line> result = null;
            int added = 0;
            int removed = 0;
            try {
                File versionFile = FileVersionStore.get(this).contentFile(versionId);
                File currentFile = new File(currentPath);
                if (!currentFile.isFile()) {
                    error = "The current file is no longer available, so there is nothing to compare.";
                } else if (versionFile.length() > MAX_DIFF_BYTES || currentFile.length() > MAX_DIFF_BYTES) {
                    error = "These files are too large to compare (limit 1 MB).";
                } else {
                    String versionText = readText(versionFile);
                    String currentText = readText(currentFile);
                    if (versionText == null || currentText == null) {
                        error = "Only text files can be compared.";
                    } else {
                        result = LineDiff.diff(versionText, currentText);
                        int[] counts = LineDiff.summary(result);
                        added = counts[0];
                        removed = counts[1];
                    }
                }
            } catch (Exception e) {
                error = e.getMessage() == null ? "Could not compare this version." : e.getMessage();
            }
            final String failure = error;
            final List<LineDiff.Line> lines = result;
            final int addedCount = added;
            final int removedCount = removed;
            runOnUiThread(() -> {
                if (failure != null) {
                    showMessage(failure);
                    return;
                }
                items.clear();
                items.addAll(lines);
                adapter.notifyDataSetChanged();
                subtitleView.setText(name + " • " + addedCount + " added · "
                        + removedCount + " removed");
                if (items.isEmpty()) {
                    showMessage("The version and the current file are identical.");
                } else {
                    messageView.setVisibility(View.GONE);
                }
            });
        }).start();
    }

    /** Returns null when the file is binary or cannot be read as text. */
    private static String readText(File file) throws Exception {
        byte[] bytes;
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_DIFF_BYTES) return null;
                out.write(buffer, 0, read);
            }
            bytes = out.toByteArray();
        }
        int sniff = Math.min(bytes.length, BINARY_SNIFF_BYTES);
        for (int i = 0; i < sniff; i++) {
            if (bytes[i] == 0) return null;
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        int replacement = text.indexOf('\uFFFD');
        if (replacement >= 0 && replacement < 64) return null;
        return text;
    }

    private void showMessage(String message) {
        subtitleView.setText("Compare with current");
        messageView.setText(message);
        messageView.setVisibility(View.VISIBLE);
        items.clear();
        adapter.notifyDataSetChanged();
    }
}
