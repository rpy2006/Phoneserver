package com.yadaventerprise.phoneserver.ui.hosting;

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import org.json.JSONArray;
import org.json.JSONObject;

/** Redacted, bounded deployment log viewer. */
public final class DeploymentLogsActivity extends AppCompatActivity {

    private String deploymentId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_deployment_logs);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Deployment Logs");
        deploymentId = getIntent().getStringExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID);
        findViewById(R.id.logs_refresh_button).setOnClickListener(v -> refresh());
        refresh();
    }

    private void refresh() {
        HostingUi.runAsync(this, () -> HostingController.logs(this, deploymentId), result -> {
            JSONArray logs = (JSONArray) result;
            TextView view = findViewById(R.id.logs_text);
            if (logs.length() == 0) {
                view.setText("No log entries yet.");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < logs.length(); i++) {
                JSONObject entry = logs.optJSONObject(i);
                if (entry == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append('[').append(entry.optString("level", "INFO")).append("] ")
                        .append(entry.optString("message", ""));
            }
            view.setText(sb.toString());
        });
    }
}
