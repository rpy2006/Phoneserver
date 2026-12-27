package com.yadaventerprise.phoneserver.ui.hosting;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shows verified Android-ABI runtime availability and concrete installation requirements. */
public final class RuntimeManagementActivity extends AppCompatActivity {

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_runtime_management);
        HostingUi.setupHeader(this, R.id.back_button, R.id.hosting_title, R.id.hosting_subtitle);
        ((TextView) findViewById(R.id.hosting_title)).setText("Runtime Management");
        ((TextView) findViewById(R.id.hosting_subtitle))
                .setText("Only verified Android ARM64 runtimes can execute builds or backends");
        list = findViewById(R.id.runtimes_list);
        findViewById(R.id.runtimes_refresh_button).setOnClickListener(v -> refresh());
        refresh();
    }

    private void refresh() {
        HostingUi.runAsync(this, () -> com.yadaventerprise.phoneserver.data.hosting.runtime
                .RuntimeRegistry.statusJson(this), result -> {
            JSONArray runtimes = (JSONArray) result;
            list.removeAllViews();
            for (int i = 0; i < runtimes.length(); i++) {
                JSONObject item = runtimes.optJSONObject(i);
                if (item != null) addCard(item);
            }
        });
    }

    private void addCard(JSONObject item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_home_card);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = 14;
        card.setLayoutParams(p);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        card.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(item.optString("name") + (item.optBoolean("available")
                ? " · Available" : " · Unavailable"));
        title.setTextColor(getColor(item.optBoolean("available")
                ? R.color.home_accent : R.color.home_text_primary));
        title.setTextSize(15);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);

        TextView body = new TextView(this);
        StringBuilder sb = new StringBuilder();
        sb.append(item.optString("status")).append('\n')
                .append("ABI: ").append(item.optString("abiCompatibility")).append('\n')
                .append("Projects: ").append(item.optJSONArray("supportedProjectTypes")).append('\n')
                .append("Resources: ").append(item.optString("resourceRequirements")).append('\n')
                .append("Dependency install: none (Android never runs untrusted installers)\n")
                .append("Setup: ").append(item.optString("installationNote"));
        body.setText(sb.toString());
        body.setTextColor(getColor(R.color.home_text_secondary));
        body.setTextSize(12);
        body.setPadding(0, 6, 0, 0);
        card.addView(body);
        list.addView(card);
    }
}
