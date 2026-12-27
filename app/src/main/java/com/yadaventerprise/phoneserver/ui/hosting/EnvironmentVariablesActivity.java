package com.yadaventerprise.phoneserver.ui.hosting;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Add or replace environment variables; existing values remain encrypted and write-only. */
public final class EnvironmentVariablesActivity extends AppCompatActivity {

    private String deploymentId = "";
    private final List<android.view.View> rows = new ArrayList<>();
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_environment_variables);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Environment Variables");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Encrypted at rest · values are never displayed");
        deploymentId = getIntent().getStringExtra(DeploymentProgressActivity.EXTRA_DEPLOYMENT_ID);
        container = findViewById(R.id.env_rows);

        findViewById(R.id.env_add_button).setOnClickListener(v -> addRow("", ""));
        findViewById(R.id.env_save_button).setOnClickListener(v -> save());
        load();
    }

    private void load() {
        HostingUi.runAsync(this, () -> HostingController.envKeys(this, deploymentId), result -> {
            @SuppressWarnings("unchecked")
            List<String> keys = (List<String>) result;
            container.removeAllViews();
            rows.clear();
            for (String key : keys) {
                if (!key.equals("PORT")) addRow(key, "");
            }
            if (rows.isEmpty()) addRow("", "");
        });
    }

    private void addRow(String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_home_card);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = 10;
        row.setLayoutParams(p);
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        row.setPadding(pad, pad, pad, pad);

        EditText keyInput = new EditText(this);
        keyInput.setHint("KEY (e.g. API_BASE_URL)");
        keyInput.setText(key);
        keyInput.setTextColor(getColor(R.color.home_text_primary));
        keyInput.setTextSize(13);
        row.addView(keyInput);

        EditText valueInput = new EditText(this);
        valueInput.setHint(key.isEmpty() ? "Value" : "New value (leave blank to keep existing)");
        valueInput.setText(value);
        valueInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        valueInput.setTextColor(getColor(R.color.home_text_primary));
        valueInput.setTextSize(13);
        row.addView(valueInput);

        TextView hint = new TextView(this);
        hint.setText(key.isEmpty() ? "New variable" : "Encrypted value saved · enter a new value to replace");
        hint.setTextColor(getColor(R.color.home_text_secondary));
        hint.setTextSize(11);
        hint.setGravity(Gravity.START);
        row.addView(hint);
        row.setTag(key);
        container.addView(row);
        rows.add(row);
    }

    private void save() {
        HostingUi.clearError(this);
        JSONObject env = new JSONObject();
        for (android.view.View view : rows) {
            LinearLayout row = (LinearLayout) view;
            EditText keyInput = (EditText) row.getChildAt(0);
            EditText valueInput = (EditText) row.getChildAt(1);
            String key = keyInput.getText().toString().trim();
            String value = valueInput.getText().toString();
            if (key.isEmpty()) continue;
            if (!com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig.isValidEnvKey(key)) {
                HostingUi.showError(this, "Invalid variable name: " + key.replaceAll("[^A-Za-z0-9_]", ""));
                return;
            }
            if (!value.isEmpty()) {
                try {
                    env.put(key, value);
                } catch (Exception ignored) {
                }
            }
        }
        HostingUi.runAsync(this, () -> {
            HostingController.update(this, deploymentId, new JSONObject().put("env", env));
            return true;
        }, ignored -> {
            HostingUi.toast(this, "Environment variables saved (encrypted)");
            load();
        });
    }
}
