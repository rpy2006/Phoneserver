package com.yadaventerprise.phoneserver.ui.modules;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationConfig;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationEngine;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationPolicy;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationRule;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationRunEntry;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookConfig;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Rule management and trigger × action matrix screen for the Automation Hub. */
public class AutomationHubActivity extends AppCompatActivity {

    private static final String[] ACTIONS = new String[]{
            AutomationPolicy.ACTION_NOTIFY,
            AutomationPolicy.ACTION_TASK,
            AutomationPolicy.ACTION_WEBHOOK
    };

    private AutomationStore store;
    private Switch enabledSwitch;
    private EditText historyInput, nameInput, targetInput, cooldownInput;
    private Spinner triggerSpinner, actionSpinner;
    private TextView matrixText, rulesText, runsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_automation_hub);
        store = AutomationStore.get(getApplicationContext());

        enabledSwitch = findViewById(R.id.switch_automation_enabled);
        historyInput = findViewById(R.id.input_automation_history);
        nameInput = findViewById(R.id.input_rule_name);
        targetInput = findViewById(R.id.input_rule_target);
        cooldownInput = findViewById(R.id.input_rule_cooldown);
        triggerSpinner = findViewById(R.id.spinner_rule_trigger);
        actionSpinner = findViewById(R.id.spinner_rule_action);
        matrixText = findViewById(R.id.automation_matrix_text);
        rulesText = findViewById(R.id.automation_rules_text);
        runsText = findViewById(R.id.automation_runs_text);

        triggerSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, AutomationPolicy.TRIGGER_LIST));
        actionSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, ACTIONS));

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.button_automation_save).setOnClickListener(v -> savePolicy());
        findViewById(R.id.button_rule_add).setOnClickListener(v -> addRule());
        findViewById(R.id.button_automation_run).setOnClickListener(v -> showRunDialog());
        findViewById(R.id.button_automation_clear).setOnClickListener(v -> clearHistory());

        new Thread(this::load).start();
    }

    private void savePolicy() {
        try {
            AutomationConfig config = store.getConfig();
            config.enabled = enabledSwitch.isChecked();
            int max;
            try {
                max = Integer.parseInt(historyInput.getText().toString().trim());
            } catch (NumberFormatException e) {
                max = config.maxHistory;
            }
            config.maxHistory = Math.max(AutomationConfig.MIN_HISTORY,
                    Math.min(AutomationConfig.MAX_HISTORY, max));
            store.saveConfig(config);
            toast("Automation policy saved");
            new Thread(this::load).start();
        } catch (Exception e) {
            toast("Could not save policy");
        }
    }

    private void addRule() {
        String action = (String) actionSpinner.getSelectedItem();
        String trigger = (String) triggerSpinner.getSelectedItem();
        String target = targetInput.getText().toString().trim();
        int cooldown;
        try {
            cooldown = Integer.parseInt(cooldownInput.getText().toString().trim());
        } catch (NumberFormatException e) {
            cooldown = 0;
        }
        AutomationRule rule = AutomationRule.create(StorageLayout.generateId(),
                System.currentTimeMillis(), nameInput.getText().toString(), trigger,
                action, target, "info", cooldown);
        if (!AutomationPolicy.isValidAction(rule.action) || rule.name.isEmpty()) {
            toast("Rule name and action are required");
            return;
        }
        if (!AutomationPolicy.ACTION_NOTIFY.equals(action)) {
            if (!AutomationPolicy.isValidTarget(action, target)) {
                toast("Valid target id is required for this action");
                return;
            }
            boolean exists = AutomationPolicy.ACTION_TASK.equals(action)
                    ? ScheduledTaskStore.get(getApplicationContext()).get(target) != null
                    : WebhookStore.get(getApplicationContext()).get(target) != null;
            if (!exists) {
                toast("The selected target does not exist");
                return;
            }
        }
        try {
            if (!store.saveRule(rule)) {
                toast("Rule limit reached");
                return;
            }
            nameInput.setText("");
            targetInput.setText("");
            toast("Rule created");
            new Thread(this::load).start();
        } catch (Exception e) {
            toast("Could not save rule");
        }
    }

    private void showRunDialog() {
        List<AutomationRule> rules = store.rules();
        if (rules.isEmpty()) {
            toast("Create a rule first");
            return;
        }
        String[] labels = new String[rules.size()];
        for (int i = 0; i < rules.size(); i++) {
            labels[i] = rules.get(i).name + " (" + rules.get(i).triggerEvent + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Run rule now")
                .setItems(labels, (dialog, which) -> new Thread(() -> {
                    AutomationRule chosen = rules.get(which);
                    AutomationRunEntry entry = AutomationEngine.runRuleNow(getApplicationContext(), chosen.id);
                    runOnUiThread(() -> {
                        if (!isFinishing()) {
                            toast(entry != null && entry.success ? "Rule succeeded" : "Rule failed");
                        }
                    });
                    load();
                }).start())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void clearHistory() {
        new Thread(() -> {
            try {
                store.clearHistory();
                load();
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void load() {
        AutomationConfig config = store.getConfig();
        List<AutomationRule> rules = store.rules();
        List<AutomationRunEntry> runs = store.history(20);
        List<ScheduledTask> tasks = ScheduledTaskStore.get(getApplicationContext()).all();
        List<WebhookConfig> hooks = WebhookStore.get(getApplicationContext()).all();
        runOnUiThread(() -> {
            if (isFinishing()) return;
            enabledSwitch.setChecked(config.enabled);
            historyInput.setText(String.valueOf(config.maxHistory));
            renderMatrix(rules);
            renderRules(rules, tasks, hooks);
            renderRuns(runs);
        });
    }

    private void renderMatrix(List<AutomationRule> rules) {
        StringBuilder sb = new StringBuilder();
        for (String action : ACTIONS) {
            int count = 0;
            for (AutomationRule rule : rules) {
                if (rule.action.equals(action) && rule.enabled) count++;
            }
            sb.append(action).append(": ").append(count).append(" active rule(s)\n");
        }
        matrixText.setText(sb.toString().trim());
    }

    private void renderRules(List<AutomationRule> rules, List<ScheduledTask> tasks,
                             List<WebhookConfig> hooks) {
        if (rules.isEmpty()) {
            rulesText.setText("No rules yet.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (AutomationRule rule : rules) {
            sb.append(rule.enabled ? "ON" : "OFF").append(" · ").append(rule.name)
                    .append(" · ").append(rule.triggerEvent).append(" → ").append(rule.action);
            if (!rule.targetId.isEmpty()) sb.append(" (").append(rule.targetId).append(")");
            sb.append(" · runs=").append(rule.runCount)
                    .append(" · ").append(rule.lastStatus.isEmpty() ? "never run" : rule.lastStatus);
            if (rule.lastRunAt > 0) sb.append(" at ").append(format.format(new Date(rule.lastRunAt)));
            sb.append('\n');
        }
        sb.append("\nAvailable task ids: ");
        List<String> taskIds = new ArrayList<>();
        for (ScheduledTask task : tasks) taskIds.add(task.id);
        sb.append(taskIds.isEmpty() ? "none" : String.join(", ", taskIds));
        sb.append("\nAvailable webhook ids: ");
        List<String> hookIds = new ArrayList<>();
        for (WebhookConfig hook : hooks) hookIds.add(hook.id);
        sb.append(hookIds.isEmpty() ? "none" : String.join(", ", hookIds));
        rulesText.setText(sb.toString().trim());
    }

    private void renderRuns(List<AutomationRunEntry> runs) {
        if (runs.isEmpty()) {
            runsText.setText("No runs recorded.");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (AutomationRunEntry entry : runs) {
            sb.append(format.format(new Date(entry.time))).append(" · ")
                    .append(entry.success ? "OK" : "FAIL").append(" · ")
                    .append(entry.ruleName).append(" · ").append(entry.triggerEvent);
            if (!entry.error.isEmpty()) sb.append(" — ").append(entry.error);
            sb.append('\n');
        }
        runsText.setText(sb.toString().trim());
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
