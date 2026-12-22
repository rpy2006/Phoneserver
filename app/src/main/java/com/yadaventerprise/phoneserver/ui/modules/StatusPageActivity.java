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
import com.yadaventerprise.phoneserver.data.modules.status.StatusIncident;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageCollector;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageConfig;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageStore;
import com.yadaventerprise.phoneserver.data.modules.status.StatusSnapshot;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Configuration and incident management screen for the Status Page. */
public class StatusPageActivity extends AppCompatActivity {

    private static final String[] SEVERITIES = new String[]{
            StatusIncident.SEVERITY_INFO,
            StatusIncident.SEVERITY_WARNING,
            StatusIncident.SEVERITY_CRITICAL
    };

    private StatusPageStore store;
    private Switch publicSwitch;
    private EditText titleInput, refreshInput, detailInput, incidentTitleInput, incidentIdInput;
    private Spinner severitySpinner;
    private TextView summaryText, incidentsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_status_page);
        store = StatusPageStore.get(getApplicationContext());

        publicSwitch = findViewById(R.id.switch_status_public);
        titleInput = findViewById(R.id.input_status_title);
        refreshInput = findViewById(R.id.input_status_refresh);
        incidentTitleInput = findViewById(R.id.input_incident_title);
        detailInput = findViewById(R.id.input_incident_detail);
        incidentIdInput = findViewById(R.id.input_incident_id);
        severitySpinner = findViewById(R.id.spinner_incident_severity);
        summaryText = findViewById(R.id.status_summary_text);
        incidentsText = findViewById(R.id.status_incidents_text);

        severitySpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, SEVERITIES));
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_status_save).setOnClickListener(v -> saveConfig());
        findViewById(R.id.button_incident_add).setOnClickListener(v -> addIncident());
        findViewById(R.id.button_incident_resolve).setOnClickListener(v -> resolveIncident());
        new Thread(this::load).start();
    }

    private void load() {
        StatusPageConfig config = store.getConfig();
        StatusSnapshot snapshot = StatusPageCollector.collect(getApplicationContext());
        List<StatusIncident> incidents = store.incidents(StatusPageConfig.MAX_INCIDENTS);
        int sampleCount = store.samples(config.maxSamples).size();
        runOnUiThread(() -> {
            if (isFinishing()) return;
            publicSwitch.setChecked(config.publicVisible);
            titleInput.setText(config.title);
            refreshInput.setText(String.valueOf(config.refreshSeconds));
            summaryText.setText(String.format(Locale.US,
                    "%s · health %d/100 · %d uptime samples · %d open incident(s) · page: /status/page",
                    snapshot.status, snapshot.healthScore, sampleCount,
                    snapshot.openIncidents));
            renderIncidents(incidents);
        });
    }

    private void renderIncidents(List<StatusIncident> incidents) {
        if (incidents.isEmpty()) {
            incidentsText.setText("No incidents recorded.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (StatusIncident incident : incidents) {
            sb.append(incident.id).append(" · ")
                    .append(incident.isOpen() ? "OPEN" : "resolved").append(" · ")
                    .append(incident.severity).append(" · ")
                    .append(format.format(new Date(incident.createdAt)))
                    .append(" · ").append(incident.title);
            if (!incident.detail.isEmpty()) sb.append(" — ").append(incident.detail);
            sb.append('\n');
        }
        incidentsText.setText(sb.toString().trim());
    }

    private void saveConfig() {
        StatusPageConfig config = readConfig();
        if (config == null) return;
        try {
            store.saveConfig(config);
            Toast.makeText(this, "Status page settings saved", Toast.LENGTH_SHORT).show();
            new Thread(this::load).start();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save settings", Toast.LENGTH_LONG).show();
        }
    }

    private StatusPageConfig readConfig() {
        StatusPageConfig config = store.getConfig();
        config.publicVisible = publicSwitch.isChecked();
        String title = titleInput.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "Title is required", Toast.LENGTH_SHORT).show();
            return null;
        }
        config.title = title;
        try {
            int refresh = Integer.parseInt(refreshInput.getText().toString().trim());
            if (refresh < StatusPageConfig.MIN_REFRESH_SECONDS
                    || refresh > StatusPageConfig.MAX_REFRESH_SECONDS) throw new NumberFormatException();
            config.refreshSeconds = refresh;
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter a refresh interval between 30 and 600", Toast.LENGTH_SHORT).show();
            return null;
        }
        return config;
    }

    private void addIncident() {
        String title = incidentTitleInput.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "Incident title is required", Toast.LENGTH_SHORT).show();
            return;
        }
        String severity = SEVERITIES[Math.max(0, severitySpinner.getSelectedItemPosition())];
        StatusIncident incident = StatusIncident.create(StorageLayout.generateId(),
                System.currentTimeMillis(), title, detailInput.getText().toString(), severity);
        try {
            store.addIncident(incident);
            NotificationHub.publish(getApplicationContext(), NotificationHub.EVENT_STATUS_INCIDENT,
                    "Status incident opened", incident.title,
                    StatusIncident.SEVERITY_CRITICAL.equals(severity)
                            ? NotificationHubConfig.SEVERITY_CRITICAL : NotificationHubConfig.SEVERITY_WARNING);
            incidentTitleInput.setText("");
            detailInput.setText("");
            Toast.makeText(this, "Incident opened: " + incident.id, Toast.LENGTH_SHORT).show();
            new Thread(this::load).start();
        } catch (Exception e) {
            Toast.makeText(this, "Could not record incident", Toast.LENGTH_LONG).show();
        }
    }

    private void resolveIncident() {
        String id = incidentIdInput.getText().toString().trim();
        if (id.isEmpty()) {
            Toast.makeText(this, "Enter an incident ID", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            StatusIncident updated = store.resolveIncident(id, System.currentTimeMillis());
            if (updated == null) {
                Toast.makeText(this, "Open incident not found", Toast.LENGTH_SHORT).show();
                return;
            }
            NotificationHub.publish(getApplicationContext(), NotificationHub.EVENT_STATUS_INCIDENT,
                    "Status incident resolved", updated.title, NotificationHubConfig.SEVERITY_INFO);
            incidentIdInput.setText("");
            Toast.makeText(this, "Incident resolved", Toast.LENGTH_SHORT).show();
            new Thread(this::load).start();
        } catch (Exception e) {
            Toast.makeText(this, "Could not resolve incident", Toast.LENGTH_LONG).show();
        }
    }
}
