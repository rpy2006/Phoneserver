package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultAuditEntry;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultConfig;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultEntry;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultPasswordGenerator;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultService;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultStore;
import com.yadaventerprise.phoneserver.ui.security.BiometricReauth;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local password vault with passphrase-gated reveal and Keystore-wrapped DEK. */
public class PasswordVaultActivity extends AppCompatActivity {

    private VaultStore store;
    private Switch enabledSwitch;
    private EditText passphraseInput, titleInput, usernameInput, urlInput, secretInput, entryIdInput;
    private TextView stateText, entriesText, revealText, auditText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_password_vault);
        store = VaultStore.get(getApplicationContext());
        enabledSwitch = findViewById(R.id.switch_vault_enabled);
        passphraseInput = findViewById(R.id.input_vault_passphrase);
        titleInput = findViewById(R.id.input_vault_title);
        usernameInput = findViewById(R.id.input_vault_username);
        urlInput = findViewById(R.id.input_vault_url);
        secretInput = findViewById(R.id.input_vault_secret);
        entryIdInput = findViewById(R.id.input_vault_entry_id);
        stateText = findViewById(R.id.vault_state_text);
        entriesText = findViewById(R.id.vault_entries_text);
        revealText = findViewById(R.id.vault_reveal_text);
        auditText = findViewById(R.id.vault_audit_text);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_vault_save_config).setOnClickListener(v -> saveConfig());
        findViewById(R.id.button_vault_init).setOnClickListener(v -> initializeVault());
        findViewById(R.id.button_vault_unlock).setOnClickListener(v -> unlock());
        findViewById(R.id.button_vault_generate).setOnClickListener(v -> generate());
        findViewById(R.id.button_vault_create).setOnClickListener(v -> createEntry());
        findViewById(R.id.button_vault_reveal).setOnClickListener(v -> reveal());
        findViewById(R.id.button_vault_delete).setOnClickListener(v -> deleteEntry());
        new Thread(this::load).start();
    }

    private void saveConfig() {
        try {
            VaultConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            store.saveConfig(config);
            toast("Vault settings saved");
            load();
        } catch (Exception e) { toast("Could not save settings"); }
    }

    private void initializeVault() {
        final String pass = passphraseInput.getText().toString();
        new Thread(() -> {
            try {
                boolean created = VaultService.initialize(getApplicationContext(), pass);
                runOnUiThread(() -> toast(created ? "Vault initialized" : "Vault already initialized"));
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not initialize vault")); }
        }).start();
    }

    private void unlock() {
        BiometricReauth.require(this, "Unlock Password Vault", () -> {
            final String pass = passphraseInput.getText().toString();
            new Thread(() -> {
                try {
                    VaultService.unlock(getApplicationContext(), pass);
                    runOnUiThread(() -> toast("Vault unlocked"));
                    load();
                } catch (Exception e) { runOnUiThread(() -> toast("Unlock failed")); }
            }).start();
        });
    }

    private void generate() {
        secretInput.setText(VaultPasswordGenerator.generate(20, true));
        toast("Password generated");
    }

    private void createEntry() {
        final String pass = passphraseInput.getText().toString();
        final String title = titleInput.getText().toString();
        final String user = usernameInput.getText().toString();
        final String url = urlInput.getText().toString();
        final String secret = secretInput.getText().toString();
        new Thread(() -> {
            try {
                VaultEntry entry = VaultService.createEntry(getApplicationContext(), pass, "", title, user, url, secret, "", "", false);
                runOnUiThread(() -> { if (!isFinishing()) { entryIdInput.setText(entry.id); secretInput.setText(""); toast("Entry saved"); } });
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Could not save entry")); }
        }).start();
    }

    private void reveal() {
        BiometricReauth.require(this, "Reveal vault secret", () -> {
            final String pass = passphraseInput.getText().toString();
            final String id = entryIdInput.getText().toString().trim();
            new Thread(() -> {
                try {
                    VaultEntry entry = store.find(id);
                    if (entry == null) { runOnUiThread(() -> toast("Entry not found")); return; }
                    VaultService.Reveal reveal = VaultService.reveal(getApplicationContext(), pass, entry);
                    final String text = "Secret: " + reveal.secret + (reveal.notes.isEmpty() ? "" : "\nNotes: " + reveal.notes);
                    runOnUiThread(() -> { if (!isFinishing()) revealText.setText(text); });
                    load();
                } catch (Exception e) { runOnUiThread(() -> toast("Reveal failed")); }
            }).start();
        });
    }

    private void deleteEntry() {
        final String pass = passphraseInput.getText().toString();
        final String id = entryIdInput.getText().toString().trim();
        new Thread(() -> {
            try {
                boolean removed = VaultService.deleteEntry(getApplicationContext(), pass, id);
                runOnUiThread(() -> toast(removed ? "Entry deleted" : "Entry not found"));
                load();
            } catch (Exception e) { runOnUiThread(() -> toast("Delete failed")); }
        }).start();
    }

    private void load() {
        try {
            VaultConfig config = store.getConfig();
            List<VaultEntry> entries = store.entries();
            List<VaultAuditEntry> audit = store.audit();
            StringBuilder sb = new StringBuilder();
            if (entries.isEmpty()) sb.append("No vault entries yet.");
            for (VaultEntry e : entries) {
                sb.append(e.favorite ? "[favorite] " : "").append(e.title.isEmpty() ? "(untitled)" : e.title)
                        .append("\n").append(e.id).append(e.username.isEmpty() ? "" : " · " + e.username)
                        .append(!e.encryptedSecret.isEmpty() ? " · secret stored" : "")
                        .append("\n");
            }
            StringBuilder ab = new StringBuilder();
            int shown = 0;
            for (VaultAuditEntry a : audit) {
                if (shown++ >= 10) break;
                ab.append(fmt(a.time)).append(" · ").append(a.action).append(a.success ? " · ok" : " · failed").append("\n");
            }
            if (ab.length() == 0) ab.append("No vault audit entries yet.");
            final String state = "Initialized: " + config.initialized + " · entries: " + entries.size() + " · enabled: " + config.enabled;
            final String entriesTextValue = sb.toString().trim();
            final String auditValue = ab.toString().trim();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                enabledSwitch.setChecked(config.enabled);
                stateText.setText(state);
                entriesText.setText(entriesTextValue);
                auditText.setText(auditValue);
            });
        } catch (Exception ignored) { }
    }

    private static String fmt(long time) {
        if (time <= 0) return "-";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(time));
    }
    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }
}
