package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsConfig;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsProvider;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsProviderRegistry;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsScheduler;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsStore;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsUpdater;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Configures dynamic DNS updates and shows real update status. */
public class DdnsActivity extends AppCompatActivity {

    private Switch enabledSwitch;
    private Spinner providerSpinner;
    private EditText hostnameInput;
    private EditText usernameInput;
    private EditText passwordInput;
    private EditText tokenInput;
    private EditText updateUrlInput;
    private EditText intervalInput;
    private TextView statusText;
    private List<DdnsProvider> providers;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ddns);

        enabledSwitch = findViewById(R.id.ddns_enabled);
        providerSpinner = findViewById(R.id.ddns_provider);
        hostnameInput = findViewById(R.id.ddns_hostname);
        usernameInput = findViewById(R.id.ddns_username);
        passwordInput = findViewById(R.id.ddns_password);
        tokenInput = findViewById(R.id.ddns_token);
        updateUrlInput = findViewById(R.id.ddns_update_url);
        intervalInput = findViewById(R.id.ddns_interval);
        statusText = findViewById(R.id.ddns_status_text);

        providers = DdnsProviderRegistry.all();
        String[] labels = new String[providers.size()];
        for (int i = 0; i < providers.size(); i++) labels[i] = providers.get(i).label();
        providerSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, labels));

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.save_button).setOnClickListener(v -> save());
        findViewById(R.id.run_now_button).setOnClickListener(v -> runNow());
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        DdnsConfig config = DdnsStore.get(getApplicationContext()).get();
        enabledSwitch.setChecked(config.enabled);
        hostnameInput.setText(config.hostname);
        usernameInput.setText(config.username);
        passwordInput.setText(config.password);
        tokenInput.setText(config.token);
        updateUrlInput.setText(config.updateUrl);
        intervalInput.setText(String.valueOf(config.intervalMinutes));
        int selected = 0;
        for (int i = 0; i < providers.size(); i++) {
            if (providers.get(i).id().equals(config.providerId)) {
                selected = i;
                break;
            }
        }
        providerSpinner.setSelection(selected);
        renderStatus(config);
    }

    private void save() {
        DdnsConfig config = new DdnsConfig();
        config.enabled = enabledSwitch.isChecked();
        int selected = providerSpinner.getSelectedItemPosition();
        config.providerId = selected >= 0 && selected < providers.size()
                ? providers.get(selected).id() : DdnsProviderRegistry.PROVIDER_CUSTOM;
        config.hostname = text(hostnameInput);
        config.username = text(usernameInput);
        config.password = text(passwordInput);
        config.token = text(tokenInput);
        config.updateUrl = text(updateUrlInput);
        config.intervalMinutes = DdnsConfig.clampInterval(parseInt(text(intervalInput), 30));
        String problem = config.validate();
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show();
            return;
        }
        DdnsStore.get(getApplicationContext()).save(config);
        DdnsScheduler.scheduleNext(getApplicationContext());
        Toast.makeText(this, "Dynamic DNS settings saved", Toast.LENGTH_SHORT).show();
        renderStatus(DdnsStore.get(getApplicationContext()).get());
    }

    private void runNow() {
        Toast.makeText(this, "Checking public IP and updating…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String result = DdnsUpdater.runOnce(getApplicationContext(), true);
            final DdnsConfig config = DdnsStore.get(getApplicationContext()).get();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                renderStatus(config);
                Toast.makeText(this, "Update: " + result, Toast.LENGTH_LONG).show();
            });
        }, "Ddns-Manual").start();
    }

    private void renderStatus(DdnsConfig config) {
        StringBuilder sb = new StringBuilder();
        sb.append("Status: ").append(config.lastStatus).append('\n');
        sb.append("Last checked: ").append(format(config.lastCheckedAt)).append('\n');
        sb.append("Last successful update: ").append(format(config.lastSuccessAt)).append('\n');
        sb.append("Last known public IP: ")
                .append(config.lastKnownIp.isEmpty() ? "none" : config.lastKnownIp).append('\n');
        if (!config.lastError.isEmpty()) sb.append("Last error: ").append(config.lastError).append('\n');
        sb.append("\nPublic IP is detected over HTTPS. A hostname is only a DNS name; this app does not prove public reachability of the PhoneServer listener.");
        statusText.setText(sb.toString());
    }

    private static String format(long millis) {
        if (millis <= 0) return "never";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(millis));
    }

    private static String text(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }

    private static int parseInt(String value, int fallback) {
        try {
            if (value == null || value.trim().isEmpty()) return fallback;
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
