package com.yadaventerprise.phoneserver.ui.sync;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.sync.SyncConfig;
import com.yadaventerprise.phoneserver.data.sync.SyncStore;
import com.yadaventerprise.phoneserver.data.sync.SyncSupport;
import com.yadaventerprise.phoneserver.security.PathGuard;

public class SyncEditActivity extends AppCompatActivity {
    public static final String EXTRA_ID = "sync_id";
    private SyncConfig config;
    private EditText nameInput, urlInput, userInput, passInput, tokenInput, localInput;
    private Spinner modeSpinner, conflictSpinner;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync_edit);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        nameInput = findViewById(R.id.input_name); urlInput = findViewById(R.id.input_url);
        userInput = findViewById(R.id.input_username); passInput = findViewById(R.id.input_password);
        tokenInput = findViewById(R.id.input_token); localInput = findViewById(R.id.input_local_path);
        modeSpinner = findViewById(R.id.spinner_mode); conflictSpinner = findViewById(R.id.spinner_conflict);
        modeSpinner.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Upload (local → remote)", "Download (remote → local)", "Two-way"}));
        conflictSpinner.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Keep both (safe)", "Prefer local", "Prefer remote"}));

        String id = getIntent().getStringExtra(EXTRA_ID);
        config = id == null ? null : SyncStore.get(this).config(id);
        if (config == null) {
            config = new SyncConfig(); config.id = StorageLayout.generateId(); config.createdAt = System.currentTimeMillis();
            ((TextView)findViewById(R.id.title_text)).setText("New sync");
        } else {
            ((TextView)findViewById(R.id.title_text)).setText("Edit sync");
        }
        bind();
        findViewById(R.id.save_button).setOnClickListener(v -> save());
    }

    private void bind() {
        nameInput.setText(config.name); urlInput.setText(config.remoteUrl);
        userInput.setText(config.username); passInput.setText(config.password); tokenInput.setText(config.bearerToken);
        localInput.setText(config.localPath);
        modeSpinner.setSelection(SyncConfig.MODE_DOWNLOAD.equals(config.mode)?1:SyncConfig.MODE_TWO_WAY.equals(config.mode)?2:0);
        conflictSpinner.setSelection(SyncConfig.CONFLICT_PREFER_LOCAL.equals(config.conflictPolicy)?1:SyncConfig.CONFLICT_PREFER_REMOTE.equals(config.conflictPolicy)?2:0);
    }

    private void save() {
        String name = nameInput.getText().toString().trim();
        String url = urlInput.getText().toString().trim();
        String local = localInput.getText().toString().trim().replace('\\','/');
        String normalized = PathGuard.normalizeRelative(local);
        if (name.isEmpty()) { Toast.makeText(this, "Name is required", Toast.LENGTH_SHORT).show(); return; }
        String validatedUrl;
        try {
            validatedUrl = SyncSupport.validateWebDavUrl(url);
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        if (normalized == null) { Toast.makeText(this, "Local path is invalid", Toast.LENGTH_SHORT).show(); return; }
        config.name = name; config.remoteUrl = validatedUrl;
        config.username = userInput.getText().toString().trim(); config.password = passInput.getText().toString();
        config.bearerToken = tokenInput.getText().toString().trim();
        config.localPath = normalized;
        int m = modeSpinner.getSelectedItemPosition();
        config.mode = m==1?SyncConfig.MODE_DOWNLOAD:m==2?SyncConfig.MODE_TWO_WAY:SyncConfig.MODE_UPLOAD;
        int c = conflictSpinner.getSelectedItemPosition();
        config.conflictPolicy = c==1?SyncConfig.CONFLICT_PREFER_LOCAL:c==2?SyncConfig.CONFLICT_PREFER_REMOTE:SyncConfig.CONFLICT_KEEP_BOTH;
        config.updatedAt = System.currentTimeMillis();
        SyncStore.get(this).upsert(config);
        Toast.makeText(this, "Sync config saved", Toast.LENGTH_SHORT).show();
        finish();
    }
}
