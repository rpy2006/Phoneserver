package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.NetworkProfile;
import com.yadaventerprise.phoneserver.data.network.NetworkProfileStore;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;

public class NetworkProfilesActivity extends AppCompatActivity {

    private TextView activeText;
    private LinearLayout listContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_network_profiles);

        activeText = findViewById(R.id.active_profile_text);
        listContainer = findViewById(R.id.profiles_container);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.add_preset_button).setOnClickListener(v -> showPresetDialog());
        findViewById(R.id.save_current_button).setOnClickListener(v -> showSaveCurrentDialog());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        NetworkProfileStore store = NetworkProfileStore.get(getApplicationContext());
        String activeId = store.getActiveProfileId();
        List<NetworkProfile> profiles = store.list();
        activeText.setText(activeId == null || activeId.isEmpty() ? "Active profile: none (current settings are manual)" : "Active profile id: " + activeId);
        listContainer.removeAllViews();
        if (profiles.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No profiles saved yet. Create a preset or save current settings.");
            empty.setTextColor(getResources().getColor(R.color.home_text_secondary));
            listContainer.addView(empty);
            return;
        }
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (NetworkProfile p : profiles) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_home_card);
            int pad = dp(14);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            card.setLayoutParams(lp);

            TextView title = new TextView(this);
            title.setText(p.name + (p.id.equals(activeId) ? " (active)" : ""));
            title.setTextColor(getResources().getColor(R.color.home_text_primary));
            title.setTextSize(15);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            card.addView(title);

            TextView body = new TextView(this);
            body.setText("Type: " + p.type
                    + "\nRemote management: " + (p.remoteSettings.enabled ? "on" : "off")
                    + " · HTTPS required: " + (p.remoteSettings.requireHttps ? "yes" : "no")
                    + "\nHTTPS listener: " + (p.httpsConfig.enabled ? "on" : "off")
                    + " · Remote file access: " + (p.allowRemoteFileAccess ? "on" : "off")
                    + "\nBandwidth: " + (p.bandwidth.enabled ? (p.bandwidth.downloadKbps + "/" + p.bandwidth.uploadKbps + " kbps down/up") : "off")
                    + "\nUpdated: " + fmt.format(new Date(p.updatedAt)));
            body.setTextColor(getResources().getColor(R.color.home_text_secondary));
            body.setTextSize(12);
            body.setPadding(0, dp(6), 0, dp(8));
            card.addView(body);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            TextView apply = actionButton("Apply");
            apply.setOnClickListener(v -> applyProfile(p.id));
            actions.addView(apply);
            TextView del = actionButton("Delete");
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            delLp.setMarginStart(dp(8));
            del.setLayoutParams(delLp);
            del.setOnClickListener(v -> confirmDelete(p));
            actions.addView(del);
            card.addView(actions);

            listContainer.addView(card);
        }
    }

    private TextView actionButton(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setBackgroundResource(R.drawable.bg_pill_light);
        t.setTextColor(getResources().getColor(R.color.home_accent));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setTextSize(12);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private void showPresetDialog() {
        final String[] types = {NetworkProfile.TYPE_LAN, NetworkProfile.TYPE_REMOTE, NetworkProfile.TYPE_PRIVATE_TUNNEL, NetworkProfile.TYPE_CUSTOM};
        final CharSequence[] labels = {"LAN (local, safest)", "Remote (HTTPS + remote management)", "Private tunnel (constrained remote)", "Custom (safe defaults)"};
        new AlertDialog.Builder(this)
                .setTitle("Create profile preset")
                .setItems(labels, (d, which) -> {
                    try {
                        NetworkProfileStore.get(getApplicationContext()).createPreset(types[which]);
                        refresh();
                    } catch (Exception e) {
                        Toast.makeText(this, "Could not create profile", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSaveCurrentDialog() {
        final EditText input = new EditText(this);
        input.setHint("Profile name");
        int pad = dp(16);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(this)
                .setTitle("Save current settings as profile")
                .setView(input)
                .setPositiveButton("Save", (d, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = "Custom";
                    try {
                        NetworkProfileStore.get(getApplicationContext()).captureCurrent(name, NetworkProfile.TYPE_CUSTOM);
                        refresh();
                        Toast.makeText(this, "Profile saved", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Could not save profile: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyProfile(String id) {
        new AlertDialog.Builder(this)
                .setTitle("Apply profile?")
                .setMessage("This will change remote access, HTTPS, file access, and bandwidth settings. The previous working config is restored if activation fails.")
                .setPositiveButton("Apply", (d, w) -> {
                    try {
                        NetworkProfileStore.get(getApplicationContext()).apply(id);
                        refresh();
                        Toast.makeText(this, "Profile applied", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        refresh();
                        Toast.makeText(this, "Profile not applied: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete(NetworkProfile p) {
        new AlertDialog.Builder(this)
                .setTitle("Delete profile?")
                .setMessage("Delete " + p.name + "? Current running settings are not changed.")
                .setPositiveButton("Delete", (d, w) -> {
                    NetworkProfileStore.get(getApplicationContext()).delete(p.id);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
