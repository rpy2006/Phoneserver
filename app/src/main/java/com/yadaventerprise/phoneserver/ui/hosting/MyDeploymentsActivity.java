package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.List;

/** List of all imports with their current lifecycle state and quick actions. */
public final class MyDeploymentsActivity extends AppCompatActivity {

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_my_deployments);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("My Deployments");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Manage imported repositories and hosting status");
        list = findViewById(R.id.deployments_list);
        findViewById(R.id.deployments_refresh_button).setOnClickListener(v -> refresh());
        refresh();
    }

    private void refresh() {
        HostingUi.runAsync(this, () -> HostingController.storage(this).list(), result -> {
            @SuppressWarnings("unchecked")
            List<DeploymentConfig> items = (List<DeploymentConfig>) result;
            list.removeAllViews();
            if (items.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("No deployments yet. Import a GitHub repository to begin.");
                empty.setTextColor(getColor(R.color.home_text_secondary));
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, 48, 0, 48);
                list.addView(empty);
                Button importBtn = new Button(this);
                importBtn.setText("Import repository");
                importBtn.setOnClickListener(v -> HostingUi.start(
                        this, ImportRepositoryActivity.class));
                list.addView(importBtn);
                return;
            }
            for (DeploymentConfig config : items) addCard(config);
        });
    }

    private void addCard(DeploymentConfig config) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_home_card);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = 14;
        card.setLayoutParams(params);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        card.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(config.projectName + " · " + config.status.name());
        title.setTextColor(getColor(R.color.home_text_primary));
        title.setTextSize(15);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);

        TextView meta = new TextView(this);
        meta.setText(config.repoUrl + "\n" + config.branch
                + (config.hostedSiteSlug.isEmpty() ? ""
                        : " · /sites/" + config.hostedSiteSlug + "/")
                + (config.lastError.isEmpty() ? "" : "\nError: " + config.lastError));
        meta.setTextColor(getColor(R.color.home_text_secondary));
        meta.setTextSize(12);
        meta.setPadding(0, 6, 0, 10);
        card.addView(meta);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button details = button("Details", v -> open(DeploymentDetailsActivity.class, config.id));
        Button logs = button("Logs", v -> open(DeploymentLogsActivity.class, config.id));
        Button deploy = button("Deploy", v -> {
            HostingController.deployAsync(this, config.id, "");
            open(DeploymentProgressActivity.class, config.id);
        });
        row.addView(details, linearWeight(1));
        row.addView(logs, linearWeight(1));
        row.addView(deploy, linearWeight(1));
        card.addView(row);
        list.addView(card);
    }

    private Button button(String label, android.view.View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setOnClickListener(listener);
        return b;
    }

    private static LinearLayout.LayoutParams linearWeight(float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        p.rightMargin = 4;
        return p;
    }

    private void open(Class<?> cls, String id) {
        Intent intent = new Intent(this, cls);
        intent.putExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID, id);
        startActivity(intent);
    }
}
