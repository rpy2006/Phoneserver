package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Intent;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Collections;

/** Step 2 of import: choose branch, subdirectory, visibility and explicit execution approval. */
public final class RepositoryConfigurationActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_repository_config);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Repository Configuration");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Review branch, subdirectory and approval before deploying");

        String url = getIntent().getStringExtra(ImportRepositoryActivity.EXTRA_REPO_URL);
        String branch = getIntent().getStringExtra(ImportRepositoryActivity.EXTRA_BRANCH);
        String commit = getIntent().getStringExtra(ImportRepositoryActivity.EXTRA_COMMIT);
        ((TextView) findViewById(R.id.config_repo_text)).setText(url
                + "\nBranch: " + (branch == null ? "main" : branch)
                + (commit == null || commit.isEmpty() ? "" : " · Commit: " + commit.substring(0, Math.min(12, commit.length()))));
        ((EditText) findViewById(R.id.config_branch_input)).setText(branch == null ? "main" : branch);
        Spinner visibility = findViewById(R.id.config_visibility_spinner);

        findViewById(R.id.config_deploy_button).setOnClickListener(v -> {
            HostingUi.clearError(this);
            String chosenBranch = ((EditText) findViewById(R.id.config_branch_input))
                    .getText().toString().trim();
            String sourceDir = ((EditText) findViewById(R.id.config_source_dir_input))
                    .getText().toString().trim();
            String vis = visibility.getSelectedItem() == null
                    ? "public" : visibility.getSelectedItem().toString();
            boolean approved = ((CheckBox) findViewById(R.id.config_approval_check)).isChecked();
            HostingUi.runAsync(this, () -> {
                DeploymentConfig config = HostingController.create(this, url, chosenBranch,
                        sourceDir, vis, Collections.emptyMap(), "", approved);
                HostingController.deployAsync(this, config.id, "");
                return config.id;
            }, result -> {
                Intent intent = new Intent(this, DeploymentProgressActivity.class);
                intent.putExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID,
                        (String) result);
                startActivity(intent);
            });
        });
    }
}
