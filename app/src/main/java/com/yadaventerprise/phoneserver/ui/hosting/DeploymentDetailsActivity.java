package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Intent;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import org.json.JSONObject;

/** Deployment configuration, actions and safe (secret-free) status display. */
public final class DeploymentDetailsActivity extends AppCompatActivity {

    private String deploymentId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_deployment_details);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Deployment Details");
        deploymentId = getIntent().getStringExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID);

        findViewById(R.id.details_deploy_button).setOnClickListener(v -> runAction(() -> {
            HostingController.deployAsync(this, deploymentId, "");
            return true;
        }, ignored -> {
            Intent intent = new Intent(this, DeploymentProgressActivity.class);
            intent.putExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID, deploymentId);
            startActivity(intent);
        }));
        findViewById(R.id.details_stop_button).setOnClickListener(
                v -> runAction(() -> { HostingController.stop(this, deploymentId); return true; },
                        ignored -> refresh()));
        findViewById(R.id.details_cancel_button).setOnClickListener(
                v -> runAction(() -> { HostingController.cancel(this, deploymentId); return true; },
                        ignored -> refresh()));
        findViewById(R.id.details_proxy_button).setOnClickListener(
                v -> runAction(() -> {
                    HostingController.setProxy(this, deploymentId, true);
                    return true;
                }, ignored -> {
                    HostingUi.toast(this, "Reverse-proxy rule prepared for loopback backend");
                    refresh();
                }));
        findViewById(R.id.details_logs_button).setOnClickListener(v -> open(DeploymentLogsActivity.class));
        findViewById(R.id.details_env_button).setOnClickListener(
                v -> open(EnvironmentVariablesActivity.class));
        findViewById(R.id.details_delete_button).setOnClickListener(
                v -> runAction(() -> { HostingController.delete(this, deploymentId); return true; },
                        ignored -> finish()));
        ((CheckBox) findViewById(R.id.details_approval_check)).setOnClickListener(v -> {
            boolean approved = ((CheckBox) v).isChecked();
            runAction(() -> {
                HostingController.update(this, deploymentId,
                        new JSONObject().put("approved", approved));
                return true;
            }, ignored -> HostingUi.toast(this,
                    approved ? "Command execution approved" : "Approval revoked"));
        });
        refresh();
    }

    private void open(Class<?> cls) {
        Intent intent = new Intent(this, cls);
        intent.putExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID, deploymentId);
        startActivity(intent);
    }

    private void runAction(HostingUi.Work<?> work,
                           HostingUi.Action<Object> onDone) {
        HostingUi.clearError(this);
        HostingUi.runAsync(this, work, onDone);
    }

    private void refresh() {
        HostingUi.runAsync(this, () -> HostingController.storage(this).get(deploymentId), result -> {
            DeploymentConfig config = (DeploymentConfig) result;
            if (config == null) {
                HostingUi.showError(this, "Deployment not found");
                return;
            }
            ((TextView) findViewById(R.id.hosting_subtitle)).setText(config.repoUrl);
            ((TextView) findViewById(R.id.details_summary)).setText(
                    "Status: " + config.status.name()
                            + "\nFramework: " + config.framework
                            + "\nBranch: " + config.branch + " · Commit: " + config.commitHash
                            + "\nSource: " + (config.sourceDir.isEmpty() ? "/" : config.sourceDir)
                            + " · Build dir: " + (config.buildDir.isEmpty() ? "/" : config.buildDir)
                            + "\nRuntime: " + (config.runtime.isEmpty() ? "static" : config.runtime)
                            + " · Internal port: " + config.internalPort
                            + "\nVisibility: " + config.visibility
                            + "\nBuild: " + (config.buildCommand.isEmpty() ? "none" : config.buildCommand)
                            + "\nStart: " + (config.startCommand.isEmpty() ? "none" : config.startCommand)
                            + "\nEnv keys: " + HostingController.envKeys(this, deploymentId));
            ((TextView) findViewById(R.id.details_site_url)).setText(
                    config.hostedSiteSlug.isEmpty() ? ""
                            : "Site: /sites/" + config.hostedSiteSlug + "/"
                            + (config.proxyHost.isEmpty() ? "" : "\nProxy: " + config.proxyHost));
            ((TextView) findViewById(R.id.details_error)).setText(config.lastError);
            ((CheckBox) findViewById(R.id.details_approval_check)).setChecked(config.approved);
        });
    }
}
