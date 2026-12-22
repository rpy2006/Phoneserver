package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubEntry;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Policy and delivery history screen for the Notification Hub. */
public class NotificationHubActivity extends AppCompatActivity {

    private static final String[] SEVERITIES = new String[]{
            NotificationHubConfig.SEVERITY_INFO,
            NotificationHubConfig.SEVERITY_WARNING,
            NotificationHubConfig.SEVERITY_CRITICAL
    };

    private NotificationHubStore store;
    private Switch enabledSwitch, localSwitch, webhookSwitch, eventsSwitch;
    private Spinner severitySpinner;
    private EditText historyInput, testTitleInput, testMessageInput;
    private TextView historyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notification_hub);
        store = NotificationHubStore.get(getApplicationContext());

        enabledSwitch = findViewById(R.id.switch_hub_enabled);
        localSwitch = findViewById(R.id.switch_hub_local);
        webhookSwitch = findViewById(R.id.switch_hub_webhook);
        eventsSwitch = findViewById(R.id.switch_hub_events);
        severitySpinner = findViewById(R.id.spinner_hub_severity);
        historyInput = findViewById(R.id.input_hub_history);
        testTitleInput = findViewById(R.id.input_hub_test_title);
        testMessageInput = findViewById(R.id.input_hub_test_message);
        historyText = findViewById(R.id.hub_history_text);

        severitySpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, SEVERITIES));
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_hub_save).setOnClickListener(v -> savePolicy());
        findViewById(R.id.button_hub_test).setOnClickListener(v -> sendTest());
        findViewById(R.id.button_hub_clear).setOnClickListener(v -> clearHistory());

        new Thread(this::load).start();
    }

    private void load() {
        NotificationHubConfig config = store.getConfig();
        List<NotificationHubEntry> entries = store.history(25);
        runOnUiThread(() -> {
            if (isFinishing()) return;
            enabledSwitch.setChecked(config.enabled);
            localSwitch.setChecked(config.localEnabled);
            webhookSwitch.setChecked(config.webhookEnabled);
            eventsSwitch.setChecked(config.systemEventsEnabled);
            severitySpinner.setSelection(Math.max(0, indexOf(config.minSeverity)));
            historyInput.setText(String.valueOf(config.maxHistory));
            renderHistory(entries);
        });
    }

    private int indexOf(String severity) {
        for (int i = 0; i < SEVERITIES.length; i++) {
            if (SEVERITIES[i].equals(severity)) return i;
        }
        return 0;
    }

    private void renderHistory(List<NotificationHubEntry> entries) {
        if (entries.isEmpty()) {
            historyText.setText("No deliveries yet.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (NotificationHubEntry entry : entries) {
            sb.append(format.format(new Date(entry.time)))
                    .append(" · ").append(entry.severity)
                    .append(" · ").append(entry.title);
            if (!entry.message.isEmpty()) sb.append(" — ").append(entry.message);
            sb.append('\n');
        }
        historyText.setText(sb.toString().trim());
    }

    private void savePolicy() {
        NotificationHubConfig config = store.getConfig();
        config.enabled = enabledSwitch.isChecked();
        config.localEnabled = localSwitch.isChecked();
        config.webhookEnabled = webhookSwitch.isChecked();
        config.systemEventsEnabled = eventsSwitch.isChecked();
        config.minSeverity = SEVERITIES[Math.max(0, severitySpinner.getSelectedItemPosition())];
        try {
            int max = Integer.parseInt(historyInput.getText().toString().trim());
            if (max < NotificationHubConfig.MIN_HISTORY || max > NotificationHubConfig.MAX_HISTORY) {
                throw new NumberFormatException();
            }
            config.maxHistory = max;
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter a limit between 20 and 500", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            store.saveConfig(config);
            Toast.makeText(this, "Notification policy saved", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save policy", Toast.LENGTH_LONG).show();
        }
    }

    private void sendTest() {
        String title = testTitleInput.getText().toString().trim();
        String message = testMessageInput.getText().toString().trim();
        NotificationHubEntry entry = NotificationHub.publish(getApplicationContext(),
                NotificationHub.EVENT_TEST, title, message, NotificationHubConfig.SEVERITY_INFO);
        Toast.makeText(this, entry == null
                ? "Notification skipped by policy" : "Test notification published",
                Toast.LENGTH_SHORT).show();
        new Thread(this::load).start();
    }

    private void clearHistory() {
        store.clearHistory();
        renderHistory(new ArrayList<>());
        Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show();
    }
}
