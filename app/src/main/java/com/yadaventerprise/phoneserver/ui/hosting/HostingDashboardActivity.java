package com.yadaventerprise.phoneserver.ui.hosting;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import org.json.JSONArray;
import org.json.JSONObject;

/** Hosting entry screen: status summary, credentials and navigation. */
public final class HostingDashboardActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hosting_dashboard);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);

        TextView title = findViewById(R.id.hosting_title);
        title.setText("GitHub Hosting");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Deploy websites from GitHub on your PhoneServer");

        findViewById(R.id.hosting_import_button).setOnClickListener(
                v -> HostingUi.start(this, ImportRepositoryActivity.class));
        findViewById(R.id.hosting_deployments_button).setOnClickListener(
                v -> HostingUi.start(this, MyDeploymentsActivity.class));
        findViewById(R.id.hosting_runtimes_button).setOnClickListener(
                v -> HostingUi.start(this, RuntimeManagementActivity.class));

        EditText tokenInput = findViewById(R.id.hosting_token_input);
        findViewById(R.id.hosting_token_save).setOnClickListener(v -> {
            HostingUi.clearError(this);
            String token = tokenInput.getText().toString().trim();
            if (!HostingController.saveGitHubToken(this, token)) {
                HostingUi.showError(this, "Invalid token format or encryption failure");
                return;
            }
            tokenInput.setText("");
            HostingUi.toast(this, "Token encrypted in app-private storage");
            refresh();
        });
        findViewById(R.id.hosting_token_remove).setOnClickListener(v -> {
            HostingController.removeGitHubToken(this);
            HostingUi.toast(this, "Saved GitHub token removed");
            refresh();
        });
        refresh();
    }

    private void refresh() {
        HostingUi.runAsync(this, () -> HostingController.overview(this), result -> {
            JSONObject overview = (JSONObject) result;
            JSONArray deployments = overview.optJSONArray("deployments");
            JSONArray runtimes = overview.optJSONArray("runtimes");
            int available = 0;
            for (int i = 0; i < runtimes.length(); i++) {
                if (runtimes.optJSONObject(i) != null
                        && runtimes.optJSONObject(i).optBoolean("available", false)) available++;
            }
            ((TextView) findViewById(R.id.hosting_summary_text)).setText(
                    deployments.length() + " deployment(s), " + overview.optInt("runningCount")
                            + " running · " + available + "/" + runtimes.length()
                            + " runtime adapters available");
            ((TextView) findViewById(R.id.hosting_server_state)).setText(
                    overview.optBoolean("serverRunning")
                            ? "Local HTTP server is online at port 8080"
                            : "Local HTTP server is offline — start PhoneServer to serve sites");
            ((TextView) findViewById(R.id.hosting_token_state)).setText(
                    overview.optBoolean("hasGitHubToken")
                            ? "Private repository token saved (Keystore-encrypted)"
                            : "No saved GitHub token — public repositories only");
        });
    }
}
