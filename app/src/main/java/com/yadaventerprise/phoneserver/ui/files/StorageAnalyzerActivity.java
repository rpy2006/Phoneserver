package com.yadaventerprise.phoneserver.ui.files;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.files.FileIndexStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.database.Records;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class StorageAnalyzerActivity extends AppCompatActivity implements StorageAnalyzerAdapter.Listener {

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_PROJECT_ID = "project_id";
    public static final String MODE_PUBLIC = "public";
    public static final String MODE_PROJECT = "project";

    private String mode;
    private String projectId;
    private TextView summaryText;
    private TextView issuesText;
    private TextView emptyText;
    private EditText searchInput;
    private View searchContentToggle;
    private boolean searchContent;
    private StorageAnalyzerAdapter adapter;
    private final List<StorageAnalyzerAdapter.Row> rows = new ArrayList<StorageAnalyzerAdapter.Row>();
    private FileIndexStore.Result lastSearch;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_storage_analyzer);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (mode == null) mode = MODE_PUBLIC;
        projectId = getIntent().getStringExtra(EXTRA_PROJECT_ID);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        TextView title = findViewById(R.id.title_text);
        title.setText(MODE_PROJECT.equals(mode) ? "Storage analyzer" : "Storage analyzer");

        summaryText = findViewById(R.id.analyzer_summary);
        issuesText = findViewById(R.id.analyzer_issues);
        emptyText = findViewById(R.id.analyzer_empty);
        searchInput = findViewById(R.id.search_input);
        searchContentToggle = findViewById(R.id.btn_search_content);

        RecyclerView recycler = findViewById(R.id.analyzer_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new StorageAnalyzerAdapter(this);
        recycler.setAdapter(adapter);

        findViewById(R.id.btn_refresh).setOnClickListener(v -> analyze());
        findViewById(R.id.btn_search).setOnClickListener(v -> runSearch(false));
        findViewById(R.id.btn_rebuild_index).setOnClickListener(v -> runSearch(true));
        searchContentToggle.setOnClickListener(v -> {
            searchContent = !searchContent;
            updateContentToggle();
            runSearch(false);
        });
        findViewById(R.id.btn_cleanup).setOnClickListener(v -> showCleanup());
        updateContentToggle();
        analyze();
        runSearch(false);
    }

    private void updateContentToggle() {
        if (searchContentToggle instanceof TextView) {
            ((TextView) searchContentToggle).setText(searchContent ? "Content: on" : "Content: off");
        }
        searchContentToggle.setAlpha(searchContent ? 1f : 0.72f);
    }

    private void analyze() {
        summaryText.setText("Analyzing…");
        issuesText.setVisibility(View.GONE);
        new Thread(() -> {
            final StringBuilder summary = new StringBuilder();
            final StringBuilder issues = new StringBuilder();
            final List<StorageAnalyzerAdapter.Row> newRows = new ArrayList<StorageAnalyzerAdapter.Row>();
            String err = null;
            try {
                if (MODE_PROJECT.equals(mode)) {
                    analyzeProject(summary, issues, newRows);
                } else {
                    analyzePublic(summary, issues, newRows);
                }
            } catch (Exception e) {
                err = e.getMessage() == null ? "Analysis failed" : e.getMessage();
            }
            final String s = summary.toString();
            final String is = issues.toString();
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (error != null) {
                    summaryText.setText("Analysis failed: " + error);
                    return;
                }
                summaryText.setText(s);
                if (is.trim().isEmpty()) {
                    issuesText.setVisibility(View.GONE);
                } else {
                    issuesText.setVisibility(View.VISIBLE);
                    issuesText.setText(is);
                }
                // keep search results if present; otherwise show analysis rows
                if (lastSearch == null || TextUtils.isEmpty(searchInput.getText().toString().trim())) {
                    rows.clear();
                    rows.addAll(newRows);
                    adapter.setRows(rows);
                    emptyText.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
                    emptyText.setText("No files found.");
                }
            });
        }, "storage-analyze").start();
    }

    private void analyzeProject(StringBuilder summary, StringBuilder issues, List<StorageAnalyzerAdapter.Row> out) throws Exception {
        if (projectId == null) throw new IllegalArgumentException("Missing project id");
        Records.ProjectRecord p = ProjectStore.get(this, projectId);
        String name = p == null ? projectId : p.name;
        List<Records.FileRecord> files = FileStore.listAll(this, projectId);
        Map<String, Long> byType = new HashMap<String, Long>();
        Map<String, Integer> countByType = new HashMap<String, Integer>();
        long total = 0;
        for (Records.FileRecord f : files) {
            if (f == null) continue;
            total += Math.max(0, f.sizeBytes);
            String k = FileIndexStore.kindOf(f.originalName);
            byType.put(k, Long.valueOf((byType.containsKey(k) ? byType.get(k).longValue() : 0L) + Math.max(0, f.sizeBytes)));
            countByType.put(k, Integer.valueOf((countByType.containsKey(k) ? countByType.get(k).intValue() : 0) + 1));
        }
        summary.append("Project: ").append(name).append("\n");
        summary.append(files.size()).append(" files • ").append(ServerStats.formatBytes(total)).append(" used");
        FileStore.Usage usage = FileStore.usage(this, projectId);
        if (usage.quotaBytes > 0) {
            summary.append(" / ").append(ServerStats.formatBytes(usage.quotaBytes)).append(" quota");
        }
        summary.append("\n\nBy type:\n").append(formatBreakdown(byType, countByType, total));

        FileStore.Issues iss = FileStore.detectIssues(this, projectId);
        if (!iss.missingFiles.isEmpty() || !iss.orphanFiles.isEmpty()) {
            issues.append("Issues: ").append(iss.missingFiles.size()).append(" missing-content record(s), ")
                    .append(iss.orphanFiles.size()).append(" orphan content file(s). Use Cleanup to review.");
        } else {
            issues.append("No missing/orphan content issues detected.");
        }

        // largest files
        List<Records.FileRecord> sorted = new ArrayList<Records.FileRecord>(files);
        Collections.sort(sorted, new Comparator<Records.FileRecord>() {
            @Override public int compare(Records.FileRecord a, Records.FileRecord b) {
                long sa = a == null ? 0 : a.sizeBytes;
                long sb = b == null ? 0 : b.sizeBytes;
                if (sa > sb) return -1; if (sa < sb) return 1; return 0;
            }
        });
        int limit = Math.min(sorted.size(), 30);
        for (int i = 0; i < limit; i++) {
            Records.FileRecord f = sorted.get(i);
            if (f == null) continue;
            StorageAnalyzerAdapter.Row row = new StorageAnalyzerAdapter.Row();
            row.kind = StorageAnalyzerAdapter.Row.KIND_PROJECT_FILE;
            row.title = f.originalName;
            row.subtitle = (f.folderPath == null || f.folderPath.isEmpty() ? "(root)" : f.folderPath) + " • " + ServerStats.formatBytes(f.sizeBytes);
            row.projectId = projectId;
            row.fileId = f.id;
            row.path = f.folderPath == null ? "" : f.folderPath;
            row.name = f.originalName;
            row.size = f.sizeBytes;
            out.add(row);
        }
    }

    private void analyzePublic(StringBuilder summary, StringBuilder issues, List<StorageAnalyzerAdapter.Row> out) {
        File root = ContentStore.getPublicFilesDir(this);
        final List<File> all = new ArrayList<File>();
        collectFiles(root, all);
        Map<String, Long> byType = new HashMap<String, Long>();
        Map<String, Integer> countByType = new HashMap<String, Integer>();
        long total = 0;
        for (File f : all) {
            total += Math.max(0, f.length());
            String k = FileIndexStore.kindOf(f.getName());
            byType.put(k, Long.valueOf((byType.containsKey(k) ? byType.get(k).longValue() : 0L) + Math.max(0, f.length())));
            countByType.put(k, Integer.valueOf((countByType.containsKey(k) ? countByType.get(k).intValue() : 0) + 1));
        }
        summary.append("Public files").append("\n");
        summary.append(all.size()).append(" files • ").append(ServerStats.formatBytes(total)).append(" total");
        summary.append("\n\nBy type:\n").append(formatBreakdown(byType, countByType, total));
        issues.append("Tip: use Search to find files by name/metadata. Content search is bounded to small text files.");

        Collections.sort(all, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                long sa = a == null ? 0 : a.length();
                long sb = b == null ? 0 : b.length();
                if (sa > sb) return -1; if (sa < sb) return 1; return 0;
            }
        });
        int limit = Math.min(all.size(), 30);
        for (int i = 0; i < limit; i++) {
            File f = all.get(i);
            StorageAnalyzerAdapter.Row row = new StorageAnalyzerAdapter.Row();
            row.kind = StorageAnalyzerAdapter.Row.KIND_PUBLIC_FILE;
            row.title = f.getName();
            row.subtitle = rel(root, f) + " • " + ServerStats.formatBytes(f.length());
            row.publicFile = f;
            row.path = rel(root, f);
            row.size = f.length();
            out.add(row);
        }
    }

    private void runSearch(final boolean rebuild) {
        final String q = searchInput.getText() == null ? "" : searchInput.getText().toString().trim();
        emptyText.setVisibility(View.GONE);
        summaryText.setText(rebuild ? "Rebuilding index…" : (q.isEmpty() ? "Loading index…" : "Searching…"));
        new Thread(() -> {
            FileIndexStore.Result r;
            String err = null;
            try {
                if (rebuild) r = FileIndexStore.get(StorageAnalyzerActivity.this).rebuildAndSearch(StorageAnalyzerActivity.this, q, searchContent);
                else r = FileIndexStore.get(StorageAnalyzerActivity.this).search(StorageAnalyzerActivity.this, q, searchContent);
            } catch (Exception e) {
                r = null; err = e.getMessage();
            }
            final FileIndexStore.Result res = r;
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (error != null || res == null) {
                    Toast.makeText(StorageAnalyzerActivity.this, "Search failed: " + error, Toast.LENGTH_LONG).show();
                    return;
                }
                lastSearch = res;
                rows.clear();
                for (FileIndexStore.Entry e : res.entries) {
                    if (MODE_PROJECT.equals(mode) && !"project".equals(e.source)) continue;
                    if (MODE_PROJECT.equals(mode) && projectId != null && !projectId.equals(e.projectId)) continue;
                    StorageAnalyzerAdapter.Row row = new StorageAnalyzerAdapter.Row();
                    row.title = e.name;
                    String meta = e.path + " • " + ServerStats.formatBytes(e.size) + " • " + e.source;
                    if (e.snippet != null && !e.snippet.isEmpty()) meta = meta + "\n" + e.snippet;
                    row.subtitle = meta;
                    row.path = e.path;
                    row.size = e.size;
                    row.name = e.name;
                    if ("project".equals(e.source)) {
                        row.kind = StorageAnalyzerAdapter.Row.KIND_PROJECT_FILE;
                        row.projectId = e.projectId;
                        row.fileId = e.fileId;
                    } else {
                        row.kind = StorageAnalyzerAdapter.Row.KIND_PUBLIC_FILE;
                        row.publicFile = FileIndexStore.resolveFile(StorageAnalyzerActivity.this, e);
                    }
                    rows.add(row);
                }
                adapter.setRows(rows);
                StringBuilder sb = new StringBuilder();
                sb.append(res.entries.size()).append(" result(s)");
                if (!q.isEmpty()) sb.append(" for \"").append(q).append("\"");
                sb.append(" • scanned ").append(res.scanned).append(" indexed file(s)");
                if (searchContent) sb.append(" • content scan: small text files only");
                summaryText.setText(sb.toString());
                issuesText.setVisibility(View.GONE);
                emptyText.setText(q.isEmpty() ? "No files indexed." : "No matches.");
                emptyText.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
            });
        }, "file-search").start();
    }

    private void showCleanup() {
        if (!MODE_PROJECT.equals(mode) || projectId == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Cleanup")
                    .setMessage("Missing/orphan cleanup is available for project storage. Public files have no metadata DB; use Duplicates/Recycle Bin for public files.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        new Thread(() -> {
            String err = null;
            FileStore.Issues issues = null;
            try { issues = FileStore.detectIssues(this, projectId); } catch (Exception e) { err = e.getMessage(); }
            final FileStore.Issues iss = issues;
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (error != null || iss == null) {
                    Toast.makeText(this, "Could not scan: " + error, Toast.LENGTH_LONG).show();
                    return;
                }
                String msg = "Missing-content records: " + iss.missingFiles.size()
                        + "\nOrphan content files: " + iss.orphanFiles.size()
                        + "\n\nMissing records point to bytes that are gone. Orphan files exist on disk without metadata. You can remove missing records and/or delete orphan files.";
                new AlertDialog.Builder(this)
                        .setTitle("Storage cleanup")
                        .setMessage(msg)
                        .setPositiveButton("Clean up", (d, w) -> doCleanup(iss))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }, "storage-issues").start();
    }

    private void doCleanup(final FileStore.Issues iss) {
        new Thread(() -> {
            int removedRecords = 0;
            int deletedOrphans = 0;
            int failed = 0;
            try {
                for (Records.FileRecord r : iss.missingFiles) {
                    try {
                        com.yadaventerprise.phoneserver.data.database.SystemDatabase.get(StorageAnalyzerActivity.this).getWritableDatabase()
                                .delete("files", "id=?", new String[]{r.id});
                        removedRecords++;
                    } catch (Exception e) { failed++; }
                }
                for (File f : iss.orphanFiles) {
                    try { if (f != null && f.exists() && f.delete()) deletedOrphans++; else failed++; } catch (Exception e) { failed++; }
                }
            } catch (Exception ignored) { failed++; }
            final int rr = removedRecords; final int d0 = deletedOrphans; final int ff = failed;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                Toast.makeText(this, "Cleanup done. Removed records: " + rr + ", deleted orphans: " + d0 + (ff > 0 ? ", failed: " + ff : ""), Toast.LENGTH_LONG).show();
                analyze();
                runSearch(true);
            });
        }, "storage-cleanup").start();
    }

    private static void collectFiles(File dir, List<File> out) {
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f == null) continue;
            String name = f.getName();
            if (name == null || name.startsWith(".")) continue;
            if (f.isDirectory()) collectFiles(f, out);
            else if (f.isFile()) out.add(f);
        }
    }

    private static String rel(File root, File f) {
        try {
            String rp = root.getAbsolutePath();
            String fp = f.getAbsolutePath();
            if (fp.startsWith(rp)) {
                String r = fp.substring(rp.length()).replace(File.separatorChar, '/');
                if (r.startsWith("/")) r = r.substring(1);
                return r.isEmpty() ? f.getName() : r;
            }
        } catch (Exception ignored) {}
        return f.getName();
    }

    private static String formatBreakdown(Map<String, Long> byType, Map<String, Integer> countByType, long total) {
        List<String> keys = new ArrayList<String>(byType.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                long va = byType.containsKey(a) ? byType.get(a).longValue() : 0;
                long vb = byType.containsKey(b) ? byType.get(b).longValue() : 0;
                if (va > vb) return -1; if (va < vb) return 1; return a.compareTo(b);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            long v = byType.get(k) == null ? 0 : byType.get(k).longValue();
            int c = countByType.get(k) == null ? 0 : countByType.get(k).intValue();
            int pct = total > 0 ? (int) Math.round((v * 100.0) / total) : 0;
            sb.append("• ").append(cap(k)).append(": ").append(ServerStats.formatBytes(v))
                    .append(" (").append(c).append(" files, ").append(pct).append("%)\n");
        }
        if (sb.length() == 0) sb.append("(no files)");
        return sb.toString().trim();
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) return "Other";
        return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }

    @Override public void onRowClick(StorageAnalyzerAdapter.Row row) {
        if (row == null) return;
        if (row.kind == StorageAnalyzerAdapter.Row.KIND_PROJECT_FILE) {
            // open containing folder in project files
            Intent i = new Intent(this, ProjectFilesActivity.class);
            i.putExtra(ProjectFilesActivity.EXTRA_PROJECT_ID, row.projectId);
            i.putExtra(ProjectFilesActivity.EXTRA_FOLDER, row.path == null ? "" : folderOf(row.path));
            startActivity(i);
        } else if (row.kind == StorageAnalyzerAdapter.Row.KIND_PUBLIC_FILE) {
            if (row.publicFile != null && row.publicFile.exists()) {
                // open containing folder in public files
                File root = ContentStore.getPublicFilesDir(this);
                String rel = rel(root, row.publicFile);
                Intent i = new Intent(this, FilesActivity.class);
                i.putExtra(FilesActivity.EXTRA_PATH, folderOf(rel));
                startActivity(i);
            } else {
                Toast.makeText(this, "File not found on disk", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private static String folderOf(String path) {
        if (path == null) return "";
        int slash = path.replace(File.separatorChar, '/').lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }
}
