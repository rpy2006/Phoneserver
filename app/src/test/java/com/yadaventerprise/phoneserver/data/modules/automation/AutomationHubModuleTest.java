package com.yadaventerprise.phoneserver.data.modules.automation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubStore;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AutomationHubModuleTest {

    @Before
    public void setUp() throws Exception {
        AutomationStore.reset();
        AutomationStore store = AutomationStore.get(RuntimeEnvironment.getApplication());
        AutomationConfig config = store.getConfig();
        config.enabled = true;
        config.maxHistory = AutomationConfig.MIN_HISTORY;
        store.saveConfig(config);
        store.clearHistory();
        NotificationHubStore.reset();
        NotificationHubConfig hubConfig = NotificationHubStore.get(RuntimeEnvironment.getApplication()).getConfig();
        hubConfig.localEnabled = false;
        hubConfig.webhookEnabled = false;
        hubConfig.systemEventsEnabled = false;
        NotificationHubStore.get(RuntimeEnvironment.getApplication()).saveConfig(hubConfig);
    }

    @Test
    public void policyValidatesTriggersActionsAndTargets() {
        assertTrue(AutomationPolicy.isValidTrigger("hub.test"));
        assertTrue(AutomationPolicy.isValidTrigger("automation.rule"));
        assertFalse(AutomationPolicy.isValidTrigger("made.up.event"));
        assertFalse(AutomationPolicy.isValidAction("shell"));
        assertTrue(AutomationPolicy.isValidAction(AutomationPolicy.ACTION_NOTIFY));
        assertTrue(AutomationPolicy.isValidTarget(AutomationPolicy.ACTION_NOTIFY, ""));
        assertFalse(AutomationPolicy.isValidTarget(AutomationPolicy.ACTION_NOTIFY, "task-1"));
        assertTrue(AutomationPolicy.isValidTarget(AutomationPolicy.ACTION_TASK, "task-1"));
        assertFalse(AutomationPolicy.isValidTarget(AutomationPolicy.ACTION_TASK, "../etc"));
        assertEquals(86_400, AutomationPolicy.clampCooldown(999_999));
        assertEquals(0, AutomationPolicy.clampCooldown(-5));
    }

    @Test
    public void ruleCooldownSanitizesAndRoundTrips() throws Exception {
        AutomationRule rule = AutomationRule.create("rule-1", 1000,
                "api_key=SECRET Backups", "hub.test", "notify", "", "critical", 60);
        assertFalse(rule.name.contains("SECRET"));
        assertEquals(NotificationHubConfig.SEVERITY_CRITICAL, rule.severity);
        assertTrue(rule.allowsRun(10_000));
        rule.lastRunAt = 10_000;
        assertFalse(rule.allowsRun(10_000 + 59_999));
        assertTrue(rule.allowsRun(10_000 + 60_000));
        rule.enabled = false;
        assertFalse(rule.allowsRun(1_000_000));

        AutomationRule copy = AutomationRule.fromJson(new JSONObject(rule.toJson().toString()));
        assertEquals(rule.id, copy.id);
        assertEquals(rule.name, copy.name);
        assertEquals(rule.cooldownSeconds, copy.cooldownSeconds);
        assertEquals(rule.severity, copy.severity);
        assertNull(AutomationRule.fromJson(null));
    }

    @Test
    public void configClampsBoundsAndRoundTrips() throws Exception {
        AutomationConfig config = AutomationConfig.fromJson(new JSONObject()
                .put("enabled", false)
                .put("maxHistory", 9999));
        assertFalse(config.enabled);
        assertEquals(AutomationConfig.MAX_HISTORY, config.maxHistory);
        AutomationConfig copy = AutomationConfig.copy(config);
        assertEquals(config.maxHistory, copy.maxHistory);
        assertEquals(AutomationConfig.MIN_HISTORY,
                AutomationConfig.fromJson(new JSONObject().put("maxHistory", 1)).maxHistory);
    }

    @Test
    public void matrixCountsEnabledRulesAndScheduledTasks() throws Exception {
        AutomationRule r1 = AutomationRule.create("r-1", 1, "One", "hub.test", "notify", "", "info", 0);
        AutomationRule r2 = AutomationRule.create("r-2", 1, "Two", "hub.test", "task", "t-1", "info", 0);
        r2.enabled = false;
        List<AutomationRule> rules = new ArrayList<>();
        rules.add(r1);
        rules.add(r2);
        ScheduledTask task = new ScheduledTask();
        task.id = "t-1";
        task.name = "Nightly";
        List<ScheduledTask> tasks = new ArrayList<>();
        tasks.add(task);

        JSONObject matrix = AutomationPolicy.buildMatrix(rules, tasks);
        JSONObject hubTest = null;
        for (int i = 0; i < matrix.getJSONArray("triggers").length(); i++) {
            JSONObject item = matrix.getJSONArray("triggers").getJSONObject(i);
            if ("hub.test".equals(item.optString("event"))) hubTest = item;
        }
        assertNotNull(hubTest);
        assertEquals(2, hubTest.getInt("rules"));
        assertEquals(1, hubTest.getInt("enabled"));
        assertEquals(1, matrix.getJSONArray("rows").length());
        assertEquals(1, matrix.getJSONArray("scheduledTasks").length());
    }

    @Test
    public void storePersistsRulesAndBoundedHistory() throws Exception {
        AutomationStore store = AutomationStore.get(RuntimeEnvironment.getApplication());
        AutomationRule rule = AutomationRule.create("rule-1", 1, "Rule", "hub.test",
                "notify", "", "info", 0);
        assertTrue(store.saveRule(rule));
        assertEquals(1, store.rules().size());
        assertEquals("Rule", store.getRule("rule-1").name);
        store.deleteRule("rule-1");
        assertTrue(store.rules().isEmpty());

        for (int i = 0; i < AutomationConfig.MIN_HISTORY + 5; i++) {
            store.append(AutomationRunEntry.create(i + 1, rule, "hub.test", true, 3, ""),
                    AutomationConfig.MIN_HISTORY);
        }
        assertEquals(AutomationConfig.MIN_HISTORY, store.history(100).size());
        assertEquals(3, store.history(3).size());
        store.clearHistory();
        assertTrue(store.history(10).isEmpty());
    }

    @Test
    public void manualRunDelegatesToNotificationHubAndLogsRun() throws Exception {
        AutomationStore store = AutomationStore.get(RuntimeEnvironment.getApplication());
        AutomationRule rule = AutomationRule.create("rule-run", 1, "Notify me", "hub.test",
                "notify", "", "info", 0);
        assertTrue(store.saveRule(rule));

        AutomationRunEntry entry = AutomationEngine.runRuleNow(
                RuntimeEnvironment.getApplication(), "rule-run");
        assertNotNull(entry);
        assertTrue(entry.success);
        assertEquals("manual.run", entry.triggerEvent);
        assertEquals(1, store.history(10).size());
        assertEquals("success", store.getRule("rule-run").lastStatus);
        assertEquals(1, store.getRule("rule-run").runCount);
        assertNull(AutomationEngine.runRuleNow(RuntimeEnvironment.getApplication(), "missing"));
    }
}
