package com.yadaventerprise.phoneserver.ui.network;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.tunnel.TunnelClientDetector;
import com.yadaventerprise.phoneserver.data.network.tunnel.WireGuardConfig;
import com.yadaventerprise.phoneserver.data.network.tunnel.WireGuardConfigStore;
import java.util.List;

/** Imports, stores and exports WireGuard configuration for an external client. */
public class WireGuardActivity extends AppCompatActivity {

    private TextView clientStatus;
    private TextView exportText;
    private LinearLayout configsContainer;
    private EditText nameInput;
    private EditText configInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wireguard);

        clientStatus = findViewById(R.id.wireguard_client_status);
        exportText = findViewById(R.id.wg_export_text);
        configsContainer = findViewById(R.id.wg_configs_container);
        nameInput = findViewById(R.id.wg_name_input);
        configInput = findViewById(R.id.wg_config_input);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.open_wireguard_button).setOnClickListener(v -> openClient());
        findViewById(R.id.import_wg_button).setOnClickListener(v -> importConfig());
    }

    @Override
    protected void onResume() {
        super.onResume();
        clientStatus.setText(TunnelClientDetector.detect(getApplicationContext(),
                TunnelClientDetector.WIREGUARD_PACKAGE).describe()
                + "\n\nPhoneServer stores configurations only. The WireGuard app creates the tunnel and handles Android VPN consent.");
        renderConfigs();
    }

    private void openClient() {
        Intent intent = TunnelClientDetector.launchIntent(
                getApplicationContext(), TunnelClientDetector.WIREGUARD_PACKAGE);
        if (intent == null) {
            Toast.makeText(this, "WireGuard is not installed or has no launcher", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open WireGuard", Toast.LENGTH_SHORT).show();
        }
    }

    private void importConfig() {
        String name = value(nameInput);
        String text = configInput.getText() == null ? "" : configInput.getText().toString();
        try {
            WireGuardConfig config = WireGuardConfig.parse(text, name);
            WireGuardConfig saved = WireGuardConfigStore.get(getApplicationContext()).save(config);
            if (saved == null) {
                Toast.makeText(this, "Configuration could not be saved", Toast.LENGTH_LONG).show();
                return;
            }
            configInput.setText("");
            nameInput.setText("");
            renderConfigs();
            Toast.makeText(this, "Configuration imported", Toast.LENGTH_SHORT).show();
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "Invalid configuration" : e.getMessage();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private void renderConfigs() {
        configsContainer.removeAllViews();
        List<WireGuardConfig> configs = WireGuardConfigStore.get(getApplicationContext()).list();
        if (configs.isEmpty()) {
            configsContainer.addView(note("No configurations imported."));
            return;
        }
        for (WireGuardConfig config : configs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, 4, 0, 4);

            TextView label = new TextView(this);
            label.setText(config.name + " · " + config.peers.size() + " peer(s)");
            label.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
            label.setTextSize(13f);
            label.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);

            row.addView(action("Show", config.id, true));
            row.addView(action("Delete", config.id, false));
            configsContainer.addView(row);
        }
    }

    private TextView action(String text, String id, boolean show) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ContextCompat.getColor(this, R.color.home_accent));
        view.setTextSize(13f);
        view.setPadding(12, 6, 12, 6);
        view.setTag(id);
        view.setOnClickListener(v -> {
            String configId = String.valueOf(v.getTag());
            if (!show) {
                WireGuardConfigStore.get(getApplicationContext()).remove(configId);
                renderConfigs();
                Toast.makeText(this, "Configuration deleted", Toast.LENGTH_SHORT).show();
                return;
            }
            for (WireGuardConfig config : WireGuardConfigStore.get(getApplicationContext()).list()) {
                if (config.id.equals(configId)) {
                    exportText.setText(config.toText(true));
                    Toast.makeText(this, "Contains your private key — copy carefully", Toast.LENGTH_LONG).show();
                    return;
                }
            }
        });
        return view;
    }

    private TextView note(String message) {
        TextView view = new TextView(this);
        view.setText(message);
        view.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
        view.setTextSize(13f);
        return view;
    }

    private static String value(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }
}
