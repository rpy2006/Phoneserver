package com.yadaventerprise.phoneserver.ui.modules;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardConfig;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardEntry;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardPolicy;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardStore;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardSyncService;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local clipboard sync controls with explicit user action and TTL-bounded history. */
public class ClipboardSyncActivity extends AppCompatActivity {

    private ClipboardStore store;
    private Switch enabledSwitch, readSwitch, writeSwitch;
    private EditText textInput, idInput;
    private TextView listText, detailText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_clipboard_sync);
        store = ClipboardStore.get(getApplicationContext());
        enabledSwitch = findViewById(R.id.switch_clipboard_enabled);
        readSwitch = findViewById(R.id.switch_clipboard_read);
        writeSwitch = findViewById(R.id.switch_clipboard_write);
        textInput = findViewById(R.id.input_clipboard_text);
        idInput = findViewById(R.id.input_clipboard_id);
        listText = findViewById(R.id.clipboard_list_text);
        detailText = findViewById(R.id.clipboard_detail_text);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_clipboard_save).setOnClickListener(v -> saveConfig());
        findViewById(R.id.button_clipboard_capture).setOnClickListener(v -> capture());
        findViewById(R.id.button_clipboard_post).setOnClickListener(v -> post());
        findViewById(R.id.button_clipboard_apply).setOnClickListener(v -> apply());
        findViewById(R.id.button_clipboard_clear).setOnClickListener(v -> clear());
        new Thread(this::load).start();
    }

    private void saveConfig() {
        try {
            ClipboardConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            config.allowRead = readSwitch.isChecked();
            config.allowWrite = writeSwitch.isChecked();
            store.saveConfig(config);
            toast("Clipboard settings saved");
            load();
        } catch (Exception e) { toast("Could not save settings"); }
    }

    private void capture() {
        new Thread(() -> {
            try {
                ClipboardEntry entry = ClipboardSyncService.captureFromDevice(getApplicationContext(), System.currentTimeMillis());
                runOnUiThread(() -> { if (!isFinishing()) { idInput.setText(entry.id); toast("Clipboard captured"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Capture failed")); }
        }).start();
    }

    private void post() {
        final String text = textInput.getText().toString();
        new Thread(() -> {
            try {
                ClipboardEntry entry = ClipboardSyncService.post(getApplicationContext(), text, ClipboardPolicy.SOURCE_API, System.currentTimeMillis());
                runOnUiThread(() -> { if (!isFinishing()) { idInput.setText(entry.id); textInput.setText(""); toast("Clipboard posted"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Post failed")); }
        }).start();
    }

    private void apply() {
        final String id = idInput.getText().toString().trim();
        new Thread(() -> {
            try {
                ClipboardEntry entry = store.find(id, System.currentTimeMillis());
                if (entry == null) { runOnUiThread(() -> toast("Entry not found or expired")); return; }
                ClipboardSyncService.applyToDevice(getApplicationContext(), entry);
                runOnUiThread(() -> toast("Applied to device clipboard"));
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Apply failed")); }
        }).start();
    }

    private void clear() {
        new Thread(() -> {
            try {
                store.clear();
                runOnUiThread(() -> { if (!isFinishing()) { detailText.setText(""); toast("Clipboard history cleared"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not clear history")); }
        }).start();
    }

    private void load() {
        try {
            ClipboardConfig config = store.getConfig();
            List<ClipboardEntry> entries = store.entries(System.currentTimeMillis());
            StringBuilder sb = new StringBuilder();
            if (entries.isEmpty()) sb.append("No clipboard history.");
            for (ClipboardEntry e : entries) {
                sb.append(e.id).append(" · ").append(e.source)
                        .append(" · ").append(e.plainContent().length()).append(" chars")
                        .append(" · expires ").append(fmt(e.expiresAt)).append("\n");
            }
            final String list = sb.toString().trim();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                enabledSwitch.setChecked(config.enabled);
                readSwitch.setChecked(config.allowRead);
                writeSwitch.setChecked(config.allowWrite);
                listText.setText(list);
            });
        } catch (Exception ignored) { }
    }

    private static String fmt(long time) {
        if (time <= 0) return "-";
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(time));
    }
    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }
}
