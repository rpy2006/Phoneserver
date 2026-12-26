package com.yadaventerprise.phoneserver.ui.modules;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteAccessEntry;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingPolicy;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingService;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Site catalogue, asset editor and access log for Website Hosting. */
public class WebsiteHostingActivity extends AppCompatActivity {

    private static final String[] VISIBILITIES = new String[]{
            WebsiteHostingPolicy.VISIBILITY_PUBLIC,
            WebsiteHostingPolicy.VISIBILITY_PASSWORD,
            WebsiteHostingPolicy.VISIBILITY_PRIVATE
    };

    private WebsiteHostingStore store;
    private Switch enabledSwitch;
    private Spinner defaultSiteSpinner, visibilitySpinner, assetSiteSpinner;
    private EditText slugInput, nameInput, assetPathInput, assetContentInput;
    private TextView sitesText, filesText, logText, publicLinkText;
    private View publicActions;
    private String currentPublicUrl = "";
    private List<HostedSite> selectedSites = new ArrayList<>();
    private List<HostedSite> assetSites = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_website_hosting);
        store = WebsiteHostingStore.get(getApplicationContext());

        enabledSwitch = findViewById(R.id.switch_website_enabled);
        defaultSiteSpinner = findViewById(R.id.spinner_website_default);
        visibilitySpinner = findViewById(R.id.spinner_site_visibility);
        assetSiteSpinner = findViewById(R.id.spinner_asset_site);
        slugInput = findViewById(R.id.input_site_slug);
        nameInput = findViewById(R.id.input_site_name);
        assetPathInput = findViewById(R.id.input_asset_path);
        assetContentInput = findViewById(R.id.input_asset_content);
        sitesText = findViewById(R.id.website_sites_text);
        filesText = findViewById(R.id.website_files_text);
        logText = findViewById(R.id.website_log_text);
        publicLinkText = findViewById(R.id.website_public_link);
        publicActions = findViewById(R.id.website_public_actions);
        findViewById(R.id.button_create_public_link).setOnClickListener(v -> confirmCreatePublicLink());
        findViewById(R.id.button_copy_public_link).setOnClickListener(v -> copyPublicLink());
        findViewById(R.id.button_open_public_link).setOnClickListener(v -> openPublicLink());

        visibilitySpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, VISIBILITIES));
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_website_save).setOnClickListener(v -> saveSettings());
        findViewById(R.id.button_site_add).setOnClickListener(v -> createSite());
        findViewById(R.id.button_asset_save).setOnClickListener(v -> saveAsset());
        findViewById(R.id.button_asset_delete).setOnClickListener(v -> deleteAsset());

        new Thread(this::load).start();
    }

    private void saveSettings() {
        try {
            WebsiteHostingConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            int pos = defaultSiteSpinner.getSelectedItemPosition();
            config.defaultSiteId = pos >= 0 && pos < selectedSites.size()
                    ? selectedSites.get(pos).id : "";
            store.saveConfig(config);
            toast("Hosting settings saved");
            new Thread(this::load).start();
        } catch (Exception e) {
            toast("Could not save settings");
        }
    }

    private void createSite() {
        String slug = slugInput.getText().toString().trim();
        String name = nameInput.getText().toString().trim();
        String visibility = (String) visibilitySpinner.getSelectedItem();
        new Thread(() -> {
            try {
                HostedSite site = WebsiteHostingService.createSite(
                        getApplicationContext(), slug, name, visibility);
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        toast("Created " + site.urlPath());
                        slugInput.setText("");
                        nameInput.setText("");
                    }
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Invalid slug, visibility or site limit"));
            }
        }).start();
    }

    private HostedSite selectedAssetSite() {
        int pos = assetSiteSpinner.getSelectedItemPosition();
        return pos >= 0 && pos < assetSites.size() ? assetSites.get(pos) : null;
    }

    private void saveAsset() {
        HostedSite site = selectedAssetSite();
        if (site == null) {
            toast("Create and select a site first");
            return;
        }
        byte[] bytes = assetContentInput.getText().toString().getBytes(StandardCharsets.UTF_8);
        String path = assetPathInput.getText().toString().trim();
        new Thread(() -> {
            try {
                WebsiteHostingService.writeAsset(getApplicationContext(), site, path, bytes);
                runOnUiThread(() -> {
                    if (!isFinishing()) toast("Asset saved");
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Invalid asset path, extension or size limit"));
            }
        }).start();
    }

    private void deleteAsset() {
        HostedSite site = selectedAssetSite();
        if (site == null) {
            toast("Select a site first");
            return;
        }
        String path = assetPathInput.getText().toString().trim();
        new Thread(() -> {
            try {
                WebsiteHostingService.deleteAsset(getApplicationContext(), site, path);
                runOnUiThread(() -> {
                    if (!isFinishing()) toast("Asset deleted");
                });
                load();
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not delete asset"));
            }
        }).start();
    }

    private void load() {
        WebsiteHostingConfig config = store.getConfig();
        List<HostedSite> sites = store.sites();
        List<WebsiteAccessEntry> log = store.accessLog(20);
        List<String> labels = new ArrayList<>();
        for (HostedSite site : sites) labels.add(site.name + " (" + site.urlPath() + ")");
        runOnUiThread(() -> {
            if (isFinishing()) return;
            enabledSwitch.setChecked(config.enabled);
            selectedSites = sites;
            assetSites = sites;
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, labels);
            defaultSiteSpinner.setAdapter(adapter);
            assetSiteSpinner.setAdapter(adapter);
            int defaultIndex = -1;
            for (int i = 0; i < sites.size(); i++) {
                if (sites.get(i).id.equals(config.defaultSiteId)) defaultIndex = i;
            }
            if (defaultIndex >= 0) defaultSiteSpinner.setSelection(defaultIndex);
            renderSites(sites, config);
            if (!sites.isEmpty()) loadAssets(sites.get(assetSiteSpinner.getSelectedItemPosition()));
            else filesText.setText("No assets listed.");
            renderLog(log);
        });
    }

    private void loadAssets(HostedSite site) {
        new Thread(() -> {
            try {
                JSONArray arr = WebsiteHostingService.listAssets(getApplicationContext(), site);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    sb.append(item.optString("path")).append(" · ")
                            .append(item.optLong("sizeBytes")).append(" bytes\n");
                }
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        filesText.setText(sb.length() == 0 ? "No assets listed." : sb.toString().trim());
                    }
                });
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void renderSites(List<HostedSite> sites, WebsiteHostingConfig config) {
        if (sites.isEmpty()) {
            sitesText.setText("No sites yet. Create one with a slug such as 'landing'.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (HostedSite site : sites) {
            sb.append(site.enabled ? "ON" : "OFF").append(" · ").append(site.name)
                    .append(" · ").append(site.urlPath()).append(" · ").append(site.visibility);
            if (site.id.equals(config.defaultSiteId)) sb.append(" · DEFAULT");
            sb.append(" · ").append(site.requestCount).append(" hit(s)");
            if (site.createdAt > 0) sb.append(" · ").append(format.format(new Date(site.createdAt)));
            sb.append('\n');
        }
        sitesText.setText(sb.toString().trim());
    }

    private void renderLog(List<WebsiteAccessEntry> log) {
        if (log.isEmpty()) {
            logText.setText("No access recorded.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (WebsiteAccessEntry entry : log) {
            sb.append(format.format(new Date(entry.time))).append(" · ")
                    .append(entry.status).append(" · ").append(entry.slug)
                    .append('/').append(entry.path);
            if (!entry.reason.isEmpty()) sb.append(" · ").append(entry.reason);
            sb.append('\n');
        }
        logText.setText(sb.toString().trim());
    }

    private void confirmCreatePublicLink() {
        int pos = defaultSiteSpinner.getSelectedItemPosition();
        if (pos < 0 || pos >= selectedSites.size()) {
            toast("Create a hosted website first");
            return;
        }
        HostedSite site = selectedSites.get(pos);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Create Public Link?")
                .setMessage("Publish " + site.urlPath() + " through a public ngrok HTTPS URL. "
                        + "The site's visibility setting (" + site.visibility + ") remains enforced. "
                        + "Your admin dashboard is not exposed publicly.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create Public Link", (d, w) -> createPublicLink(site.urlPath()))
                .show();
    }

    private void createPublicLink(String route) {
        final NgrokTunnelManager manager = NgrokTunnelManager.get(this);
        new Thread(() -> {
            try {
                if (!manager.hasToken()) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "Configure your ngrok authtoken in Network > Tunnel Manager > ngrok Public Access first",
                            Toast.LENGTH_LONG).show());
                    return;
                }
                if (!manager.statusJson().optBoolean("connected")) {
                    manager.setPublicExposureConfirmed(true);
                    manager.start("local-admin", "");
                    long deadline = System.currentTimeMillis() + 28_000L;
                    while (System.currentTimeMillis() < deadline
                            && !manager.statusJson().optBoolean("connected")) {
                        Thread.sleep(700L);
                    }
                }
                String url = manager.publicLink(route);
                runOnUiThread(() -> {
                    if (url.isEmpty()) {
                        String err = manager.statusJson().optString("lastError", "");
                        toast(err.isEmpty() ? "Could not create public link; check ngrok tunnel status" : err);
                    } else {
                        currentPublicUrl = url;
                        renderPublicLink();
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Public website link", url));
                        toast("Public link created and copied");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not create public link"));
            }
        }, "PhoneServer-PublicWebsiteLink").start();
    }

    private void renderPublicLink() {
        if (currentPublicUrl.isEmpty()) {
            publicLinkText.setVisibility(View.GONE);
            publicActions.setVisibility(View.GONE);
        } else {
            publicLinkText.setText("Public URL (ngrok): " + currentPublicUrl);
            publicLinkText.setVisibility(View.VISIBLE);
            publicActions.setVisibility(View.VISIBLE);
        }
    }

    private void copyPublicLink() {
        if (currentPublicUrl.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Public website link", currentPublicUrl));
        toast("Public URL copied");
    }

    private void openPublicLink() {
        if (currentPublicUrl.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(currentPublicUrl)));
        } catch (Exception e) {
            toast("No browser available");
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
