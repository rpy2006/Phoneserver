package com.yadaventerprise.phoneserver.ui.sync;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.sync.SyncConfig;
import com.yadaventerprise.phoneserver.data.sync.SyncManager;
import com.yadaventerprise.phoneserver.data.sync.SyncRun;
import com.yadaventerprise.phoneserver.data.sync.SyncStateStore;
import com.yadaventerprise.phoneserver.data.sync.SyncStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SyncConfigActivity extends AppCompatActivity {
    private LinearLayout list;
    private TextView empty;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable(){ @Override public void run(){ render(); handler.postDelayed(this, 2000);} };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync_config);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        list = findViewById(R.id.sync_list);
        empty = findViewById(R.id.sync_empty);
        findViewById(R.id.add_sync_button).setOnClickListener(v -> startActivity(new Intent(this, SyncEditActivity.class)));
    }
    @Override protected void onResume(){ super.onResume(); render(); handler.postDelayed(tick, 2000); }
    @Override protected void onPause(){ super.onPause(); handler.removeCallbacks(tick); }

    private void render() {
        list.removeAllViews();
        List<SyncConfig> configs = SyncStore.get(this).configs();
        empty.setVisibility(configs.isEmpty()?android.view.View.VISIBLE:android.view.View.GONE);
        for (final SyncConfig c : configs) {
            LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_home_card); int pad=dp(14); card.setPadding(pad,pad,pad,pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT); lp.bottomMargin=dp(10); card.setLayoutParams(lp);
            TextView title = tv(c.name==null||c.name.isEmpty()?"Sync config":c.name, 15, R.color.home_text_primary, true);
            String meta = modeLabel(c.mode) + " • " + c.localPath + "\n" + c.remoteUrl;
            if (c.lastRunAt>0) meta += "\nLast: " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(c.lastRunAt)) + " • " + c.lastStatus;
            if (c.lastError!=null && !c.lastError.isEmpty() && !"completed".equals(c.lastStatus)) meta += "\n" + c.lastError;
            TextView body = tv(meta, 12, R.color.home_text_secondary, false);
            LinearLayout actions = new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL);
            TextView run = action("Sync now"); run.setOnClickListener(v -> runNow(c));
            TextView logs = action("Logs"); logs.setOnClickListener(v -> startActivity(new Intent(this, SyncLogActivity.class).putExtra(SyncLogActivity.EXTRA_CONFIG_ID, c.id)));
            TextView edit = action("Edit"); edit.setOnClickListener(v -> startActivity(new Intent(this, SyncEditActivity.class).putExtra(SyncEditActivity.EXTRA_ID, c.id)));
            TextView del = action("Delete"); del.setOnClickListener(v -> confirmDelete(c));
            actions.addView(run); actions.addView(logs); actions.addView(edit); actions.addView(del);
            card.addView(title); card.addView(body); card.addView(actions);
            list.addView(card);
        }
    }

    private void runNow(SyncConfig c) {
        if (c.remoteUrl == null || c.remoteUrl.trim().isEmpty()) { Toast.makeText(this, "Set a WebDAV URL first", Toast.LENGTH_SHORT).show(); return; }
        try {
            SyncRun run = SyncManager.get(this).start(c.id);
            Toast.makeText(this, "Sync started", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, SyncLogActivity.class).putExtra(SyncLogActivity.EXTRA_CONFIG_ID, c.id).putExtra(SyncLogActivity.EXTRA_RUN_ID, run.id));
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage()==null?"Could not start sync":e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void confirmDelete(final SyncConfig c) {
        new AlertDialog.Builder(this).setTitle("Delete sync config?").setMessage(c.name + "\nThis removes the config, local run logs and sync baseline. Remote and public files are left untouched.")
                .setPositiveButton("Delete", (d,w) -> {
                    SyncStore.get(this).deleteConfigData(c.id);
                    SyncStateStore.get(this).removeConfig(c.id);
                    render();
                })
                .setNegativeButton("Cancel", null).show();
    }

    static String modeLabel(String mode) {
        if (SyncConfig.MODE_DOWNLOAD.equals(mode)) return "Download (remote → local)";
        if (SyncConfig.MODE_TWO_WAY.equals(mode)) return "Two-way";
        return "Upload (local → remote)";
    }

    private TextView tv(String text, int size, int colorRes, boolean bold) {
        TextView t = new TextView(this); t.setText(text); t.setTextSize(size); t.setTextColor(getResources().getColor(colorRes));
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }
    private TextView action(String text) {
        TextView t = new TextView(this); t.setText(text); t.setTextSize(12); t.setTextColor(getResources().getColor(R.color.home_accent));
        t.setPadding(dp(0), dp(10), dp(14), dp(0)); return t;
    }
    private int dp(int v){ return Math.round(v * getResources().getDisplayMetrics().density); }
}
