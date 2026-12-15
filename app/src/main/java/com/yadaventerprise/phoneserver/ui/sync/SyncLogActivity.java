package com.yadaventerprise.phoneserver.ui.sync;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.sync.SyncLogEntry;
import com.yadaventerprise.phoneserver.data.sync.SyncManager;
import com.yadaventerprise.phoneserver.data.sync.SyncRun;
import com.yadaventerprise.phoneserver.data.sync.SyncStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SyncLogActivity extends AppCompatActivity {
    public static final String EXTRA_CONFIG_ID = "config_id";
    public static final String EXTRA_RUN_ID = "run_id";

    private String configId;
    private String runId;
    private LinearLayout runsList;
    private LinearLayout logList;
    private TextView title;
    private TextView status;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable(){ @Override public void run(){ render(); handler.postDelayed(this, 1500);} };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync_log);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        runsList = findViewById(R.id.runs_list); logList = findViewById(R.id.log_list);
        title = findViewById(R.id.title_text); status = findViewById(R.id.status_text);
        configId = getIntent().getStringExtra(EXTRA_CONFIG_ID);
        runId = getIntent().getStringExtra(EXTRA_RUN_ID);
        findViewById(R.id.pause_button).setOnClickListener(v -> doPause());
        findViewById(R.id.cancel_button).setOnClickListener(v -> doCancel());
        findViewById(R.id.resume_button).setOnClickListener(v -> doResume());
    }
    @Override protected void onResume(){ super.onResume(); render(); handler.postDelayed(tick, 1500); }
    @Override protected void onPause(){ super.onPause(); handler.removeCallbacks(tick); }

    private void render() {
        List<SyncRun> runs = SyncStore.get(this).runs(configId);
        runsList.removeAllViews();
        if (runs.isEmpty()) {
            runsList.addView(small("No sync runs yet."));
        } else {
            for (final SyncRun r : runs) {
                TextView row = small(fmt(r.startedAt) + " • " + r.status + " • " + r.filesCopied + " copied, " + r.filesSkipped + " skipped, " + r.conflicts + " conflicts, " + r.errors + " errors");
                row.setTextColor(getResources().getColor(runId!=null && runId.equals(r.id)?R.color.home_accent:R.color.home_text_secondary));
                row.setPadding(0, dp(6), 0, dp(6));
                row.setOnClickListener(v -> { runId = r.id; render(); });
                runsList.addView(row);
                if (runId == null) runId = r.id;
            }
        }
        SyncRun selected = runId == null ? null : SyncStore.get(this).run(runId);
        if (selected == null && !runs.isEmpty()) selected = runs.get(0);
        if (selected != null) {
            runId = selected.id;
            title.setText((selected.configName==null||selected.configName.isEmpty()?"Sync":selected.configName) + " log");
            status.setText(selected.status + (selected.message==null||selected.message.isEmpty()?"":" • " + selected.message)
                    + "\nCopied " + selected.filesCopied + ", skipped " + selected.filesSkipped + ", conflicts " + selected.conflicts + ", errors " + selected.errors
                    + ", bytes " + selected.bytesCopied);
        } else {
            title.setText("Sync log");
            status.setText("No run selected.");
        }
        logList.removeAllViews();
        if (selected == null) { logList.addView(small("No log entries.")); return; }
        List<SyncLogEntry> logs = SyncStore.get(this).logs(selected.id);
        if (logs.isEmpty()) logList.addView(small("No log entries."));
        for (SyncLogEntry e : logs) {
            TextView row = small(fmt(e.at) + " [" + e.level + "/" + e.action + "] " + e.path + (e.message==null||e.message.isEmpty()?"":" — " + e.message));
            row.setPadding(0, dp(4), 0, dp(4));
            row.setTextColor(getResources().getColor("error".equals(e.level)?R.color.offline_red:"warn".equals(e.level)?R.color.home_accent:R.color.home_text_secondary));
            logList.addView(row);
        }
    }

    private void doPause() {
        if (runId == null) return;
        SyncManager.get(this).pause(runId);
        Toast.makeText(this, "Pause requested", Toast.LENGTH_SHORT).show();
    }
    private void doCancel() {
        if (runId == null) return;
        new AlertDialog.Builder(this).setTitle("Cancel sync?").setMessage("The current sync will stop after the current file operation.")
                .setPositiveButton("Cancel sync", (d,w)->{ SyncManager.get(this).cancel(runId); Toast.makeText(this,"Cancel requested",Toast.LENGTH_SHORT).show(); })
                .setNegativeButton("Keep running", null).show();
    }
    private void doResume() {
        if (configId == null) { Toast.makeText(this, "Missing sync config", Toast.LENGTH_SHORT).show(); return; }
        try { SyncManager.get(this).resume(configId); Toast.makeText(this, "Sync resumed (new run)", Toast.LENGTH_SHORT).show(); }
        catch (Exception e) { Toast.makeText(this, e.getMessage()==null?"Could not resume":e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    private TextView small(String s) { TextView t=new TextView(this); t.setText(s); t.setTextSize(12); t.setTextColor(getResources().getColor(R.color.home_text_secondary)); return t; }
    private String fmt(long ts){ if (ts<=0) return ""; return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(ts)); }
    private int dp(int v){ return Math.round(v * getResources().getDisplayMetrics().density); }
}
