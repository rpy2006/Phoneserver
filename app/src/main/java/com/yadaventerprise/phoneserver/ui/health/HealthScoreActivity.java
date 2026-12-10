package com.yadaventerprise.phoneserver.ui.health;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.health.HealthMetric;
import com.yadaventerprise.phoneserver.data.health.HealthRecommendation;
import com.yadaventerprise.phoneserver.data.health.HealthScore;
import com.yadaventerprise.phoneserver.data.health.HealthScoreCalculator;
import com.yadaventerprise.phoneserver.data.health.HealthScoreStore;
import com.yadaventerprise.phoneserver.ui.security.SecurityCenterActivity;
import com.yadaventerprise.phoneserver.ui.security.BackupScheduleActivity;
import com.yadaventerprise.phoneserver.ui.system.ProcessManagerActivity;
import com.yadaventerprise.phoneserver.ui.system.ResourceMonitorActivity;
import com.yadaventerprise.phoneserver.ui.system.SystemManagementActivity;
import com.yadaventerprise.phoneserver.ui.system.WatchdogDashboardActivity;
import com.yadaventerprise.phoneserver.ui.maintenance.MaintenanceActivity;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HealthScoreActivity extends AppCompatActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView scoreValue;
    private TextView scoreStatus;
    private TextView scoreSummary;
    private TextView updatedText;
    private LinearLayout metricsContainer;
    private LinearLayout recommendationsContainer;
    private LinearLayout historyContainer;
    private ScoreRingView scoreRing;
    private boolean running;
    private boolean calculating;
    private final Runnable autoRefresh = new Runnable() {
        @Override public void run() {
            if (!running) return;
            refresh(false);
            handler.postDelayed(this, 30000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health_score);
        scoreValue = findViewById(R.id.score_value);
        scoreStatus = findViewById(R.id.score_status);
        scoreSummary = findViewById(R.id.score_summary);
        updatedText = findViewById(R.id.updated_text);
        metricsContainer = findViewById(R.id.metrics_container);
        recommendationsContainer = findViewById(R.id.recommendations_container);
        historyContainer = findViewById(R.id.history_container);
        scoreRing = findViewById(R.id.score_ring);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh(true));
    }

    @Override protected void onResume() {
        super.onResume();
        running = true;
        refresh(true);
        handler.removeCallbacks(autoRefresh);
        handler.postDelayed(autoRefresh, 30000L);
    }

    @Override protected void onPause() {
        running = false;
        handler.removeCallbacks(autoRefresh);
        super.onPause();
    }

    private void refresh(final boolean showLoading) {
        if (calculating) return;
        calculating = true;
        if (showLoading) updatedText.setText("Calculating health score…");
        new Thread(() -> {
            final HealthScore score = HealthScoreCalculator.calculate(getApplicationContext());
            HealthScoreStore.get(getApplicationContext()).append(score);
            final List<HealthScore> history = HealthScoreStore.get(getApplicationContext()).list(20);
            runOnUiThread(() -> {
                calculating = false;
                if (isFinishing()) return;
                bindScore(score);
                bindHistory(history);
            });
        }).start();
    }

    private void bindScore(HealthScore score) {
        int color = HealthScore.colorForStatus(score.status);
        scoreValue.setText(String.valueOf(score.overallScore));
        scoreValue.setTextColor(color);
        scoreStatus.setText(score.status);
        scoreStatus.setTextColor(color);
        scoreSummary.setText(score.summary);
        updatedText.setText("Updated " + formatTime(score.time)
                + " · " + score.availableWeight + "/" + score.maxWeight + " weight available"
                + (score.complete ? "" : " · missing data lowers score"));
        scoreRing.setScore(score.overallScore, color);

        metricsContainer.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final HealthMetric m : score.metrics) {
            View row = inflater.inflate(R.layout.item_health_metric, metricsContainer, false);
            ((TextView) row.findViewById(R.id.metric_name)).setText(m.name);
            ((TextView) row.findViewById(R.id.metric_weight)).setText("Weight " + m.weight);
            TextView metricScore = row.findViewById(R.id.metric_score);
            if (m.available) {
                metricScore.setText(m.score + "/100");
                metricScore.setTextColor(HealthScore.colorForStatus(HealthScore.statusFor(m.score)));
            } else {
                metricScore.setText("No data");
                metricScore.setTextColor(0xFF8A8A8A);
            }
            ((TextView) row.findViewById(R.id.metric_value)).setText(m.value == null ? "" : m.value);
            ((TextView) row.findViewById(R.id.metric_detail)).setText(m.detail == null ? "" : m.detail);
            View bar = row.findViewById(R.id.metric_bar_fill);
            int pct = m.available ? m.score : 0;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bar.getLayoutParams();
            lp.weight = Math.max(0, pct);
            bar.setLayoutParams(lp);
            View barEmpty = row.findViewById(R.id.metric_bar_empty);
            LinearLayout.LayoutParams lp2 = (LinearLayout.LayoutParams) barEmpty.getLayoutParams();
            lp2.weight = Math.max(0, 100 - pct);
            barEmpty.setLayoutParams(lp2);
            bar.setBackgroundColor(m.available ? HealthScore.colorForStatus(HealthScore.statusFor(m.score)) : 0xFFCCCCCC);

            TextView action = row.findViewById(R.id.metric_action);
            if (m.actionTarget != null && !m.actionTarget.isEmpty()) {
                action.setVisibility(View.VISIBLE);
                action.setText(m.actionLabel == null || m.actionLabel.isEmpty() ? "Open" : m.actionLabel);
                action.setOnClickListener(v -> openTarget(m.actionTarget));
            } else {
                action.setVisibility(View.GONE);
            }
            metricsContainer.addView(row);
        }

        recommendationsContainer.removeAllViews();
        if (score.recommendations.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No recommendations. Current metrics look healthy.");
            empty.setTextColor(getResources().getColor(R.color.home_text_secondary));
            empty.setTextSize(13f);
            recommendationsContainer.addView(empty);
        } else {
            for (final HealthRecommendation r : score.recommendations) {
                View row = inflater.inflate(R.layout.item_health_recommendation, recommendationsContainer, false);
                TextView badge = row.findViewById(R.id.rec_badge);
                String sev = r.severity == null ? "info" : r.severity;
                badge.setText(sev.toUpperCase(Locale.US));
                int c = "critical".equals(sev) ? 0xFFC94A4A : ("warning".equals(sev) ? 0xFFCC8A2B : 0xFF2F6A45);
                badge.setTextColor(c);
                ((TextView) row.findViewById(R.id.rec_title)).setText(r.title == null ? "" : r.title);
                ((TextView) row.findViewById(R.id.rec_detail)).setText(r.detail == null ? "" : r.detail);
                TextView action = row.findViewById(R.id.rec_action);
                if (r.actionTarget != null && !r.actionTarget.isEmpty()) {
                    action.setVisibility(View.VISIBLE);
                    action.setText(r.actionLabel == null || r.actionLabel.isEmpty() ? "Open" : r.actionLabel);
                    action.setOnClickListener(v -> openTarget(r.actionTarget));
                } else {
                    action.setVisibility(View.GONE);
                }
                recommendationsContainer.addView(row);
            }
        }
    }

    private void bindHistory(List<HealthScore> history) {
        historyContainer.removeAllViews();
        if (history == null || history.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No history yet. Refresh to record the first score.");
            empty.setTextColor(getResources().getColor(R.color.home_text_secondary));
            empty.setTextSize(13f);
            historyContainer.addView(empty);
            return;
        }

        // trend summary
        TextView trend = new TextView(this);
        trend.setText(buildTrend(history));
        trend.setTextColor(getResources().getColor(R.color.home_text_secondary));
        trend.setTextSize(13f);
        trend.setPadding(0, 0, 0, dp(10));
        historyContainer.addView(trend);

        // simple bar chart for recent scores
        LinearLayout chart = new LinearLayout(this);
        chart.setOrientation(LinearLayout.HORIZONTAL);
        chart.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(90)));
        chart.setPadding(0, 0, 0, dp(10));
        int start = Math.max(0, history.size() - 12);
        for (int i = start; i < history.size(); i++) {
            HealthScore s = history.get(i);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            colLp.setMarginEnd(dp(4));
            col.setLayoutParams(colLp);
            col.setGravity(android.view.Gravity.BOTTOM);

            View bar = new View(this);
            int h = Math.max(dp(4), (int) (dp(70) * (s.overallScore / 100f)));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h);
            bar.setLayoutParams(barLp);
            bar.setBackgroundColor(HealthScore.colorForStatus(s.status));
            col.addView(bar);

            TextView label = new TextView(this);
            label.setText(String.valueOf(s.overallScore));
            label.setTextSize(9f);
            label.setTextColor(getResources().getColor(R.color.home_text_secondary));
            label.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            col.addView(label);
            chart.addView(col);
        }
        historyContainer.addView(chart);

        // recent entries (latest first)
        int count = 0;
        for (int i = history.size() - 1; i >= 0 && count < 8; i--, count++) {
            HealthScore s = history.get(i);
            TextView row = new TextView(this);
            row.setText(formatTime(s.time) + "  ·  " + s.overallScore + "/100 " + s.status
                    + (s.complete ? "" : "  ·  incomplete"));
            row.setTextColor(getResources().getColor(R.color.home_text_secondary));
            row.setTextSize(12f);
            row.setPadding(0, dp(4), 0, dp(4));
            historyContainer.addView(row);
        }
    }

    private String buildTrend(List<HealthScore> history) {
        if (history == null || history.size() < 2) return "Trend: not enough history yet.";
        HealthScore latest = history.get(history.size() - 1);
        // 24h ago approx
        long dayAgo = latest.time - 24L * 60L * 60L * 1000L;
        HealthScore dayRef = null;
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).time <= dayAgo) { dayRef = history.get(i); break; }
        }
        if (dayRef == null) dayRef = history.get(0);
        int delta = latest.overallScore - dayRef.overallScore;
        String dir = delta == 0 ? "stable" : (delta > 0 ? "up +" + delta : "down " + delta);
        return "Trend: " + dir + " compared with earlier recorded score (" + dayRef.overallScore + " → " + latest.overallScore + ")."
                + "  Daily/weekly views use recorded history snapshots.";
    }

    private void openTarget(String target) {
        if (target == null) return;
        Intent intent = null;
        if (HealthScoreCalculator.TARGET_WATCHDOG.equals(target)) intent = new Intent(this, WatchdogDashboardActivity.class);
        else if (HealthScoreCalculator.TARGET_RESOURCE.equals(target)) intent = new Intent(this, ResourceMonitorActivity.class);
        else if (HealthScoreCalculator.TARGET_PROCESS.equals(target)) intent = new Intent(this, ProcessManagerActivity.class);
        else if (HealthScoreCalculator.TARGET_BACKUP.equals(target)) intent = new Intent(this, BackupScheduleActivity.class);
        else if (HealthScoreCalculator.TARGET_SECURITY.equals(target)) intent = new Intent(this, SecurityCenterActivity.class);
        else if (HealthScoreCalculator.TARGET_MAINTENANCE.equals(target)) intent = new Intent(this, MaintenanceActivity.class);
        else if (HealthScoreCalculator.TARGET_SYSTEM.equals(target)) intent = new Intent(this, SystemManagementActivity.class);
        if (intent != null) startActivity(intent);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String formatTime(long t) { return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(t)); }
}
