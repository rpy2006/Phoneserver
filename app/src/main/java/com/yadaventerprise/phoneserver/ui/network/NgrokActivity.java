package com.yadaventerprise.phoneserver.ui.network;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.util.Locale;
import org.json.JSONObject;

/** Network > ngrok management UI for the official agent tunnel. */
public class NgrokActivity extends AppCompatActivity {
    private static final long REFRESH_INTERVAL_MS = 3000L;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isFinishing()) {
                refreshUi();
                uiHandler.postDelayed(this, REFRESH_INTERVAL_MS);
            }
        }
    };
    private final NgrokTunnelManager.Listener listener = this::refreshUi;

    private TextView statusText;
    private TextView publicUrlText;
    private TextView detailsText;
    private TextView errorText;
    private TextView publicLinkText;
    private TextView localAccessText;
    private EditText tokenInput;
    private EditText pathInput;
    private CheckBox confirmExposure;
    private CheckBox autoReconnect;
    private NgrokTunnelManager manager;
    private String activePublicUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ngrok);
        manager = NgrokTunnelManager.get(this);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.ngrok_status);
        publicUrlText = findViewById(R.id.ngrok_public_url);
        detailsText = findViewById(R.id.ngrok_details);
        errorText = findViewById(R.id.ngrok_error);
        publicLinkText = findViewById(R.id.ngrok_public_link);
        localAccessText = findViewById(R.id.ngrok_local_access);
        tokenInput = findViewById(R.id.ngrok_token_input);
        pathInput = findViewById(R.id.ngrok_path_input);
        confirmExposure = findViewById(R.id.ngrok_confirm_exposure);
        autoReconnect = findViewById(R.id.ngrok_auto_reconnect);

        findViewById(R.id.ngrok_save_token).setOnClickListener(v -> saveToken());
        findViewById(R.id.ngrok_remove_token).setOnClickListener(v -> confirmRemoveToken());
        findViewById(R.id.ngrok_start).setOnClickListener(v -> confirmStart());
        findViewById(R.id.ngrok_stop).setOnClickListener(v -> run(() -> manager.stop("local-admin", "")));
        findViewById(R.id.ngrok_reconnect).setOnClickListener(v -> run(() -> manager.reconnect("local-admin", "")));
        findViewById(R.id.ngrok_test).setOnClickListener(v -> run(this::testConnection));
        findViewById(R.id.ngrok_copy).setOnClickListener(v -> copyUrl(activePublicUrl, "Public tunnel URL"));
        findViewById(R.id.ngrok_open).setOnClickListener(v -> openUrl(activePublicUrl));
        findViewById(R.id.ngrok_create_link).setOnClickListener(v -> createPublicLink());

        renderLocalAccess();
        manager.addListener(listener);
        refreshUi();
        uiHandler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS);
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(refreshRunnable);
        manager.removeListener(listener);
        super.onDestroy();
    }

    private void run(Runnable work) {
        new Thread(() -> {
            try {
                work.run();
            } catch (Exception e) {
                runOnUiThread(() -> toast("ngrok operation failed: " + safeMessage(e)));
            }
        }, "PhoneServer-NgrokUi").start();
    }

    private void saveToken() {
        String token = tokenInput.getText().toString().trim();
        run(() -> {
            if (!manager.setToken(token)) {
                runOnUiThread(() -> toast("Invalid ngrok authtoken (expected 16+ token characters)"));
                return;
            }
            if (confirmExposure.isChecked()) manager.setPublicExposureConfirmed(true);
            manager.setAutoReconnect(autoReconnect.isChecked());
            runOnUiThread(() -> {
                tokenInput.setText("");
                toast("ngrok authtoken saved encrypted");
                refreshUi();
            });
        });
    }

    private void confirmRemoveToken() {
        new AlertDialog.Builder(this)
                .setTitle("Remove ngrok authtoken?")
                .setMessage("The stored token is deleted and any active public tunnel is stopped. Local access is unaffected.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> run(() -> {
                    manager.clearToken("local-admin", "");
                    runOnUiThread(() -> toast("ngrok authtoken removed"));
                }))
                .show();
    }

    private void confirmStart() {
        new AlertDialog.Builder(this)
                .setTitle("Create public ngrok tunnel?")
                .setMessage("This exposes PhoneServer's HTTP server to the public internet via an HTTPS URL. "
                        + "Admin paths are blocked publicly and local access remains available. Continue?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create tunnel", (d, w) -> run(() -> {
                    manager.setPublicExposureConfirmed(true);
                    manager.setAutoReconnect(autoReconnect.isChecked());
                    manager.start("local-admin", "");
                }))
                .show();
    }

    private void testConnection() {
        run(() -> {
            JSONObject result = manager.testConnection();
            boolean ok = result.optBoolean("ok", false);
            String msg = ok
                    ? "ngrok agent online; endpoint " + result.optString("publicUrl", "")
                    : "Not connected: " + result.optString("error", "agent offline");
            runOnUiThread(() -> toast(msg));
        });
    }

    private void createPublicLink() {
        String path = pathInput.getText().toString().trim();
        if (path.isEmpty()) {
            toast("Enter a website path or share route");
            return;
        }
        if (path.contains("..") || path.contains("\\")) {
            toast("Invalid path");
            return;
        }
        run(() -> {
            String url = manager.publicLink(path);
            runOnUiThread(() -> {
                if (url.isEmpty()) {
                    toast("Create a connected public tunnel first");
                } else {
                    publicLinkText.setText(url);
                    publicLinkText.setVisibility(View.VISIBLE);
                    copyUrl(url, "Public link");
                }
            });
        });
    }

    private void copyUrl(String url, String label) {
        if (url == null || url.isEmpty()) {
            toast("No public URL yet. Create the tunnel first.");
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText(label, url));
        toast("URL copied");
    }

    private void openUrl(String url) {
        if (url == null || url.isEmpty()) {
            toast("No public URL yet. Create the tunnel first.");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("No browser available");
        }
    }

    private void refreshUi() {
        JSONObject s = manager.statusJson();
        String status = s.optString("status", "Disconnected");
        activePublicUrl = s.optString("publicUrl", "");
        statusText.setText(status + (s.optBoolean("connected") ? " · Public HTTPS active" : " · Local access unaffected"));
        publicUrlText.setText(activePublicUrl.isEmpty()
                ? "Public URL: " + (s.optString("lastPublicUrl", "").isEmpty()
                    ? "-" : s.optString("lastPublicUrl") + " (offline)")
                : "Public URL: " + activePublicUrl);
        long seconds = s.optLong("durationSeconds", 0);
        detailsText.setText(String.format(Locale.US,
                "Upstream: %s\nLocal direct URL: %s\nDuration: %d:%02d:%02d\nLast attempt: %s\nAuthtoken: %s\nAgent: %s",
                s.optString("upstream", "-"),
                s.optString("localUrl", "-"),
                seconds / 3600, (seconds % 3600) / 60, seconds % 60,
                s.optString("lastAttemptText", "-"),
                s.optBoolean("hasToken") ? "Stored (Keystore-encrypted)" : "Not configured",
                s.optBoolean("agentInstalled") ? "Official arm64 v" + s.optString("agentVersion") : "Unavailable"));
        String err = s.optString("lastError", "");
        if (err.isEmpty()) {
            errorText.setVisibility(View.GONE);
        } else {
            errorText.setText("Last error: " + err);
            errorText.setVisibility(View.VISIBLE);
        }
        confirmExposure.setChecked(s.optBoolean("publicExposureConfirmed"));
        autoReconnect.setChecked(s.optBoolean("autoReconnect", true));
        ((Button) findViewById(R.id.ngrok_start)).setEnabled(s.optBoolean("agentInstalled")
                && s.optBoolean("hasToken") && s.optBoolean("serverRunning"));
        ((Button) findViewById(R.id.ngrok_copy)).setEnabled(!activePublicUrl.isEmpty());
        ((Button) findViewById(R.id.ngrok_open)).setEnabled(!activePublicUrl.isEmpty());
        String lastLink = s.optString("lastPublicLink", "");
        if (!lastLink.isEmpty()) {
            publicLinkText.setText(lastLink);
            publicLinkText.setVisibility(View.VISIBLE);
        }
    }

    private void renderLocalAccess() {
        StringBuilder sb = new StringBuilder();
        sb.append("Server port: ").append(ServerService.PORT).append('\n');
        sb.append("Direct URL: http://").append(NgrokTunnelManager.safeHost(NetworkUtils.getLocalIpAddress()))
                .append(':').append(ServerService.PORT).append('\n');
        for (NetworkUtils.AddressInfo info : NetworkUtils.getNetworkAddresses()) {
            if ("ipv4".equalsIgnoreCase(info.family) && !info.address.startsWith("127.")) {
                sb.append(info.interfaceName).append(": http://").append(info.address)
                        .append(':').append(ServerService.PORT).append('\n');
            }
        }
        localAccessText.setText(sb.toString().trim());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private static String safeMessage(Exception e) {
        String s = e.getMessage();
        return s == null || s.length() > 200 ? e.getClass().getSimpleName() : s;
    }
}
