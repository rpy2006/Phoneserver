package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore;
import java.util.List;

/** Manages the tightly constrained, host-based reverse proxy. */
public class ReverseProxyActivity extends AppCompatActivity {

    private Switch enabledSwitch;
    private LinearLayout rulesContainer;
    private EditText publicHostInput;
    private EditText upstreamHostInput;
    private EditText upstreamPortInput;
    private EditText pathPrefixInput;
    private Switch requireTlsSwitch;
    private Switch requireAuthSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reverse_proxy);

        enabledSwitch = findViewById(R.id.proxy_enabled);
        rulesContainer = findViewById(R.id.rules_container);
        publicHostInput = findViewById(R.id.public_host);
        upstreamHostInput = findViewById(R.id.upstream_host);
        upstreamPortInput = findViewById(R.id.upstream_port);
        pathPrefixInput = findViewById(R.id.path_prefix);
        requireTlsSwitch = findViewById(R.id.require_tls);
        requireAuthSwitch = findViewById(R.id.require_auth);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.save_enabled_button).setOnClickListener(v -> {
            ProxyRuleStore.get(getApplicationContext()).setEnabled(enabledSwitch.isChecked());
            Toast.makeText(this, "Reverse proxy enable state saved", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.add_rule_button).setOnClickListener(v -> addRule());
    }

    @Override
    protected void onResume() {
        super.onResume();
        enabledSwitch.setChecked(ProxyRuleStore.get(getApplicationContext()).isEnabled());
        renderRules();
    }

    private void renderRules() {
        rulesContainer.removeAllViews();
        List<ProxyRule> rules = ProxyRuleStore.get(getApplicationContext()).list();
        if (rules.isEmpty()) {
            rulesContainer.addView(note("No rules configured."));
            return;
        }
        for (ProxyRule rule : rules) {
            StringBuilder text = new StringBuilder();
            text.append(rule.publicHost).append(" -> ")
                    .append(rule.upstreamHost).append(':').append(rule.upstreamPort);
            text.append('\n').append(rule.requireTls ? "HTTPS upstream" : "HTTP upstream")
                    .append(" · ").append(rule.requireAuth ? "password required" : "no password");
            if (!rule.pathPrefix.isEmpty()) text.append(" · path ").append(rule.pathPrefix);
            if (!rule.enabled) text.append(" · disabled");

            TextView row = new TextView(this);
            row.setText(text.toString());
            row.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
            row.setTextSize(13f);
            rulesContainer.addView(row);

            TextView remove = new TextView(this);
            remove.setText("Remove");
            remove.setTextColor(ContextCompat.getColor(this, R.color.home_accent));
            remove.setTextSize(13f);
            remove.setPadding(0, 4, 0, 14);
            remove.setTag(rule.id);
            remove.setOnClickListener(v -> {
                ProxyRuleStore.get(getApplicationContext()).remove(String.valueOf(v.getTag()));
                renderRules();
                Toast.makeText(this, "Rule removed", Toast.LENGTH_SHORT).show();
            });
            rulesContainer.addView(remove);
        }
    }

    private TextView note(String message) {
        TextView view = new TextView(this);
        view.setText(message);
        view.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
        view.setTextSize(13f);
        view.setGravity(Gravity.START);
        return view;
    }

    private void addRule() {
        ProxyRule rule = new ProxyRule();
        rule.enabled = true;
        rule.publicHost = value(publicHostInput);
        rule.upstreamHost = value(upstreamHostInput);
        try {
            rule.upstreamPort = Integer.parseInt(value(upstreamPortInput));
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter a valid upstream port", Toast.LENGTH_SHORT).show();
            return;
        }
        rule.pathPrefix = value(pathPrefixInput);
        rule.requireTls = requireTlsSwitch.isChecked();
        rule.requireAuth = requireAuthSwitch.isChecked();
        String problem = rule.validate();
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show();
            return;
        }
        ProxyRuleStore.get(getApplicationContext()).add(rule);
        publicHostInput.setText("");
        upstreamHostInput.setText("");
        upstreamPortInput.setText("");
        pathPrefixInput.setText("");
        renderRules();
        Toast.makeText(this, "Rule added", Toast.LENGTH_SHORT).show();
    }

    private static String value(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }
}
