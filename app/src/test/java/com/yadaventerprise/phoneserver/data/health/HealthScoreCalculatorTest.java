package com.yadaventerprise.phoneserver.data.health;

import static org.junit.Assert.*;

import org.junit.Test;

public class HealthScoreCalculatorTest {

    @Test
    public void statusThresholds() {
        assertEquals(HealthScore.STATUS_EXCELLENT, HealthScore.statusFor(100));
        assertEquals(HealthScore.STATUS_EXCELLENT, HealthScore.statusFor(90));
        assertEquals(HealthScore.STATUS_GOOD, HealthScore.statusFor(89));
        assertEquals(HealthScore.STATUS_GOOD, HealthScore.statusFor(75));
        assertEquals(HealthScore.STATUS_FAIR, HealthScore.statusFor(74));
        assertEquals(HealthScore.STATUS_FAIR, HealthScore.statusFor(55));
        assertEquals(HealthScore.STATUS_POOR, HealthScore.statusFor(54));
        assertEquals(HealthScore.STATUS_POOR, HealthScore.statusFor(35));
        assertEquals(HealthScore.STATUS_CRITICAL, HealthScore.statusFor(34));
        assertEquals(HealthScore.STATUS_CRITICAL, HealthScore.statusFor(0));
    }

    @Test
    public void weightedScoreUsesAvailableMetricsButMissingIsNotHealthy() {
        HealthScore score = new HealthScore();
        score.maxWeight = 100;
        score.metrics.add(metric(HealthScoreCalculator.ID_AVAILABILITY, "Availability", 20, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_STORAGE, "Storage capacity", 15, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_MEMORY, "Memory pressure", 15, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_API_ERRORS, "API error rate", 15, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_BACKUPS, "Backup status", 15, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_SECURITY, "Security warnings", 10, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_SERVICE_FAILURES, "Service failures", 10, 0, false));

        HealthScoreCalculator.applyTotals(score);

        // 90 available points out of 100 max; missing 10 does NOT count as healthy
        assertEquals(90, score.overallScore);
        assertEquals(90, score.availableWeight);
        assertFalse(score.complete);
        assertEquals(HealthScore.STATUS_EXCELLENT, score.status);
        assertTrue(score.recommendations.stream().anyMatch(r -> r.id.contains("service_failures")));
        assertTrue(score.reasons.stream().anyMatch(r -> r.toLowerCase().contains("unavailable")));
    }

    @Test
    public void poorMetricsGenerateActionableRecommendations() {
        HealthScore score = new HealthScore();
        score.maxWeight = 100;
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_AVAILABILITY, "Availability", 20, 20, true,
                "Server down", HealthScoreCalculator.TARGET_WATCHDOG, "Open Watchdog", "Restart server"));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_STORAGE, "Storage capacity", 15, 30, true,
                "Storage low", HealthScoreCalculator.TARGET_MAINTENANCE, "Open Maintenance", "Clean temp files"));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_MEMORY, "Memory pressure", 15, 80, true,
                "Memory ok", HealthScoreCalculator.TARGET_RESOURCE, "Open Resource Monitor", ""));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_API_ERRORS, "API error rate", 15, 40, true,
                "Errors high", HealthScoreCalculator.TARGET_SYSTEM, "Open System Management", "Check logs"));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_BACKUPS, "Backup status", 15, 50, true,
                "Backup stale", HealthScoreCalculator.TARGET_BACKUP, "Open Backup Schedule", "Run backup"));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_SECURITY, "Security warnings", 10, 60, true,
                "Warnings", HealthScoreCalculator.TARGET_SECURITY, "Open Security Center", "Review events"));
        score.metrics.add(metricWithAction(HealthScoreCalculator.ID_SERVICE_FAILURES, "Service failures", 10, 10, true,
                "Failures", HealthScoreCalculator.TARGET_WATCHDOG, "Open Watchdog", "Inspect failures"));

        HealthScoreCalculator.applyTotals(score);

        // weighted points: 4+5+12+6+8+6+1 = 42 (Math.round halves up)
        assertEquals(42, score.overallScore);
        assertEquals(HealthScore.STATUS_POOR, score.status);
        assertTrue(score.complete);

        // Recommendations exist for poor categories and include actions
        HealthRecommendation availability = find(score, HealthScoreCalculator.ID_AVAILABILITY);
        assertNotNull(availability);
        assertEquals("critical", availability.severity);
        assertEquals(HealthScoreCalculator.TARGET_WATCHDOG, availability.actionTarget);

        HealthRecommendation storage = find(score, HealthScoreCalculator.ID_STORAGE);
        assertNotNull(storage);
        assertEquals(HealthScoreCalculator.TARGET_MAINTENANCE, storage.actionTarget);

        // healthy-ish memory should not generate a recommendation
        assertNull(find(score, HealthScoreCalculator.ID_MEMORY));
    }

    @Test
    public void missingDataCountsAsUnavailableAndDoesNotInflateScore() {
        HealthScore score = new HealthScore();
        score.maxWeight = 100;
        // only one tiny metric available and perfect; rest missing
        score.metrics.add(metric(HealthScoreCalculator.ID_AVAILABILITY, "Availability", 20, 100, true));
        score.metrics.add(metric(HealthScoreCalculator.ID_STORAGE, "Storage capacity", 15, 0, false));
        score.metrics.add(metric(HealthScoreCalculator.ID_MEMORY, "Memory pressure", 15, 0, false));
        score.metrics.add(metric(HealthScoreCalculator.ID_API_ERRORS, "API error rate", 15, 0, false));
        score.metrics.add(metric(HealthScoreCalculator.ID_BACKUPS, "Backup status", 15, 0, false));
        score.metrics.add(metric(HealthScoreCalculator.ID_SECURITY, "Security warnings", 10, 0, false));
        score.metrics.add(metric(HealthScoreCalculator.ID_SERVICE_FAILURES, "Service failures", 10, 0, false));

        HealthScoreCalculator.applyTotals(score);

        assertEquals(20, score.overallScore);
        assertEquals(20, score.availableWeight);
        assertFalse(score.complete);
        assertEquals(HealthScore.STATUS_CRITICAL, score.status);
        // missing data should produce recommendations
        assertTrue(score.recommendations.size() >= 6);
    }

    private static HealthMetric metric(String id, String name, int weight, int score, boolean available) {
        HealthMetric m = new HealthMetric();
        m.id = id;
        m.name = name;
        m.weight = weight;
        m.score = score;
        m.available = available;
        m.value = available ? (score + "/100") : "No data";
        m.detail = available ? "ok" : "No data";
        m.actionTarget = HealthScoreCalculator.TARGET_SYSTEM;
        m.actionLabel = "Open";
        return m;
    }

    private static HealthMetric metricWithAction(String id, String name, int weight, int score, boolean available,
                                                 String value, String target, String label, String recommendation) {
        HealthMetric m = metric(id, name, weight, score, available);
        m.value = value;
        m.actionTarget = target;
        m.actionLabel = label;
        m.recommendation = recommendation;
        return m;
    }

    private static HealthRecommendation find(HealthScore score, String id) {
        for (HealthRecommendation r : score.recommendations) {
            if (id.equals(r.id)) return r;
        }
        return null;
    }
}
