package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Step 1 of import: validate a GitHub URL, inspect branches and resolve the head commit. */
public final class ImportRepositoryActivity extends AppCompatActivity {

    public static final String EXTRA_REPO_URL = "repo_url";
    public static final String EXTRA_BRANCH = "branch";
    public static final String EXTRA_COMMIT = "commit";

    private String inspectedCommit = "";
    private String repoUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_import_repository);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Import Repository");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Inspect a public or private GitHub repository");
        Spinner branchSpinner = findViewById(R.id.import_branch_spinner);
        branchSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, new ArrayList<>()));

        EditText urlInput = findViewById(R.id.import_repo_url);
        EditText tokenInput = findViewById(R.id.import_token_input);
        if (getIntent().hasExtra(EXTRA_REPO_URL)) {
            urlInput.setText(getIntent().getStringExtra(EXTRA_REPO_URL));
        }

        findViewById(R.id.import_inspect_button).setOnClickListener(v -> {
            HostingUi.clearError(this);
            final String url = urlInput.getText().toString().trim();
            final String token = tokenInput.getText().toString().trim();
            HostingUi.runAsync(this, () -> {
                if (!token.isEmpty()) {
                    if (!HostingController.saveGitHubToken(this, token)) {
                        throw new HostingController.HostingException(
                                "Invalid GitHub token format or encryption failure");
                    }
                }
                return HostingController.inspect(this, url, token, "");
            }, result -> {
                if (!token.isEmpty()) {
                    tokenInput.setText("");
                    HostingUi.toast(this, "Token encrypted in app-private storage");
                }
                applyInspection((JSONObject) result, url);
            });
        });

        findViewById(R.id.import_continue_button).setOnClickListener(v -> {
            String url = urlInput.getText().toString().trim();
            if (url.isEmpty()) {
                HostingUi.showError(this, "Enter a repository URL first");
                return;
            }
            Object selected = branchSpinner.getSelectedItem();
            String branch = selected == null ? "main" : selected.toString();
            Intent intent = new Intent(this, RepositoryConfigurationActivity.class);
            intent.putExtra(EXTRA_REPO_URL, url);
            intent.putExtra(EXTRA_BRANCH, branch);
            intent.putExtra(EXTRA_COMMIT, inspectedCommit);
            startActivity(intent);
        });
    }

    private void applyInspection(JSONObject info, String url) {
        repoUrl = info.optString("fullName", url);
        inspectedCommit = info.optString("commitHash", "");
        List<String> branches = new ArrayList<>();
        JSONArray arr = info.optJSONArray("branches");
        for (int i = 0; i < arr.length(); i++) {
            String name = arr.optString(i, "");
            if (!name.isEmpty()) branches.add(name);
        }
        if (branches.isEmpty()) branches.add(info.optString("defaultBranch", "main"));
        Spinner spinner = findViewById(R.id.import_branch_spinner);
        spinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, branches));
        String def = info.optString("defaultBranch", "main");
        for (int i = 0; i < branches.size(); i++) {
            if (branches.get(i).equals(def)) {
                spinner.setSelection(i);
                break;
            }
        }
        ((TextView) findViewById(R.id.import_commit_text)).setText(repoUrl
                + (info.optBoolean("private") ? " (private)" : " (public)")
                + "\nHead commit: " + (inspectedCommit.isEmpty()
                        ? "unavailable" : inspectedCommit.substring(0, Math.min(12, inspectedCommit.length()))));
    }
}
