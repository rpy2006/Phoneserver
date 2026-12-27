package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStatus;
import org.json.JSONArray;
import org.json.JSONObject;

/** Step 3 of import: live lifecycle progress with cancellation and error reporting. */
public final class DeploymentProgressActivity extends AppCompatActivity {

    public static final String EXTRA_DEPLOYMENT_ID = "deployment_id";
    private static final long POLL_MS = 700L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String deploymentId = "";
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_deployment_progress);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Deployment Progress");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Queued → Downloading → Validating → Detecting → Starting → Running");
        deploymentId = getIntent().getStringExtra(EXTRA_DEPLOYMENT_ID);

        findViewById(R.id.progress_cancel_button).setOnClickListener(v -> {
            if (deploymentId.isEmpty()) return;
            HostingUi.clearError(this);
            HostingUi.runAsync(this, () -> {
                HostingController.cancel(this, deploymentId);
                return true;
            }, ignored -> refresh());
        });
        findViewById(R.id.progress_logs_button).setOnClickListener(v -> {
            Intent intent = new Intent(this, DeploymentLogsActivity.class);
            intent.putExtra(EXTRA_DEPLOYMENT_ID, deploymentId);
            startActivity(intent);
        });
        findViewById(R.id.progress_details_button).setOnClickListener(v -> {
            Intent intent = new Intent(this, DeploymentDetailsActivity.class);
            intent.putExtra(EXTRA_DEPLOYMENT_ID, deploymentId);
            startActivity(intent);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(pollTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(pollTask);
    }

    private void refresh() {
        if (deploymentId.isEmpty()) return;
        new Thread(() -> {
            DeploymentConfig config = HostingController.storage(this).get(deploymentId);
            JSONArray events = HostingController.events(this, deploymentId);
            runOnUiThread(() -> render(config, events));
        }, "PhoneServer-hosting-poll").start();
    }

    private void render(DeploymentConfig config, JSONArray events) {
        if (config == null) {
            HostingUi.showError(this, "Deployment not found");
            handler.removeCallbacks(pollTask);
            return;
        }
        DeploymentStatus status = config.status;
        ((TextView) findViewById(R.id.progress_stage_text)).setText(status.name());
        ((ProgressBar) findViewById(R.id.progress_bar)).setProgress(percent(status));
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, events.length() - 6); i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e == null) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.optString("from", "")).append(" → ").append(e.optString("to", ""))
                    .append(": ").append(e.optString("reason", ""));
        }
        if (!config.lastError.isEmpty()) {
            sb.append("\nError: ").append(config.lastError);
            HostingUi.showError(this, config.lastError);
        }
        ((TextView) findViewById(R.id.progress_detail_text)).setText(
                status.isTerminal() ? "Final state: " + status.name() : "In progress…");
        ((TextView) findViewById(R.id.progress_live_text)).setText(sb.toString());
        findViewById(R.id.progress_cancel_button).setEnabled(status.isInFlight());
        if (status.isTerminal()) handler.removeCallbacks(pollTask);
    }

    private static int percent(DeploymentStatus status) {
        switch (status) {
            case QUEUED: return 8;
            case DOWNLOADING: return 22;
            case VALIDATING: return 36;
            case DETECTING: return 50;
            case INSTALLING_DEPENDENCIES: return 62;
            case BUILDING: return 72;
            case STARTING: return 88;
            case RUNNING: return 100;
            default: return 100;
        }
    }
}
