package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.ConnectionHistoryStore;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.network.http.NetworkApi;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shows live PhoneServer-owned connections and bounded observed history. */
public class ConnectionMonitorActivity extends AppCompatActivity {

    private static final long REFRESH_INTERVAL_MS = 5000L;
    private static final int HISTORY_ROWS = 10;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView summaryText;
    private TextView activeText;
    private LinearLayout activeList;
    private LinearLayout recentList;
    private LinearLayout historyList;
    private volatile boolean loading;
    private final Runnable poll = () -> {
        refresh();
        handler.postDelayed(this.poll, REFRESH_INTERVAL_MS);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_connection_monitor);

        summaryText = findViewById(R.id.connection_summary_text);
        activeText = findViewById(R.id.active_connections_text);
        activeList = findViewById(R.id.active_connections_list);
        recentList = findViewById(R.id.recent_connections_list);
        historyList = findViewById(R.id.connection_history_list);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(poll);
        poll.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private void refresh() {
        if (loading) return;
        loading = true;
        new Thread(() -> {
            JSONObject snapshot = null;
            JSONArray history = new JSONArray();
            String error = "";
            try {
                snapshot = NetworkApi.connectionsJson(getApplicationContext());
                history = ConnectionHistoryStore.get(getApplicationContext()).list(HISTORY_ROWS);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final JSONObject finalSnapshot = snapshot;
            final JSONArray finalHistory = history;
            final String finalError = error;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) bind(finalSnapshot, finalHistory, finalError);
                loading = false;
            });
        }, "AdvancedNetworking-Connections").start();
    }

    private void bind(JSONObject snapshot, JSONArray history, String error) {
        if (!error.isEmpty()) {
            summaryText.setText("Connection state unavailable: " + error);
            return;
        }
        if (snapshot == null) {
            summaryText.setText("Connection state unavailable.");
            return;
        }
        summaryText.setText(formatSummary(snapshot));
        JSONArray active = snapshot.optJSONArray("active");
        JSONArray recent = snapshot.optJSONArray("recent");
        activeText.setText(active == null || active.length() == 0
                ? "No active PhoneServer connections."
                : active.length() + " connection(s) currently being handled.");
        renderRows(activeList, active, true);
        renderRows(recentList, recent, false);
        renderHistory(history);
    }

    private void renderRows(LinearLayout container, JSONArray records, boolean active) {
        container.removeAllViews();
        if (records == null || records.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText(active ? "None right now." : "No completed connections recorded yet.");
            empty.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
            empty.setTextSize(12f);
            container.addView(empty);
            return;
        }
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null) continue;
            ViewGroup row = (ViewGroup) getLayoutInflater().inflate(
                    R.layout.item_network_connection, container, false);
            ((TextView) row.findViewById(R.id.connection_title)).setText(connectionTitle(record));
            ((TextView) row.findViewById(R.id.connection_detail)).setText(connectionDetail(record, active));
            TextView status = row.findViewById(R.id.connection_status);
            status.setText(connectionStatus(record, active));
            boolean healthy = active || "closed".equals(record.optString("state", ""));
            status.setTextColor(ContextCompat.getColor(this,
                    healthy && !record.optBoolean("blocked") ? R.color.home_accent : R.color.offline_red));
            container.addView(row);
        }
    }

    private void renderHistory(JSONArray history) {
        historyList.removeAllViews();
        if (history == null || history.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("No snapshots yet. Each refresh records one bounded aggregate sample.");
            empty.setTextColor(ContextCompat.getColor(this, R.color.home_text_secondary));
            empty.setTextSize(12f);
            historyList.addView(empty);
            return;
        }
        for (int i = 0; i < history.length(); i++) {
            JSONObject entry = history.optJSONObject(i);
            if (entry == null) continue;
            ViewGroup row = (ViewGroup) getLayoutInflater().inflate(
                    R.layout.item_network_connection, historyList, false);
            ((TextView) row.findViewById(R.id.connection_title)).setText(
                    "Snapshot · " + formatTime(entry.optLong("generatedAt")));
            ((TextView) row.findViewById(R.id.connection_detail)).setText(formatHistoryDetail(entry));
            TextView status = row.findViewById(R.id.connection_status);
            status.setText(Math.max(0, entry.optInt("activeCount")) + " active");
            status.setTextColor(ContextCompat.getColor(this, R.color.home_accent));
            historyList.addView(row);
        }
    }

    static String formatSummary(JSONObject snapshot) {
        JSONObject summary = snapshot.optJSONObject("summary");
        if (summary == null) return "Connection summary unavailable.";
        StringBuilder text = new StringBuilder();
        text.append("Server: ").append(summary.optBoolean("serverRunning") ? "running" : "stopped").append('\n');
        text.append("Active handler slots: ").append(Math.max(0, summary.optInt("activeHandlerCount")))
                .append(" (PhoneServer listeners)\n");
        text.append("Tracked open connections: ")
                .append(Math.max(0, snapshot.optInt("activeCount"))).append('\n');
        text.append("Recent unique client IPs: ")
                .append(Math.max(0, summary.optInt("recentClientIps"))).append(" (5-minute window)\n");
        text.append("Requests: ").append(Math.max(0, summary.optLong("requestCount")))
                .append(" · errors: ").append(Math.max(0, summary.optLong("errorCount")))
                .append(" · blocked: ").append(Math.max(0, summary.optLong("blockedCount"))).append('\n');
        text.append("Average latency: ").append(Math.max(0, summary.optLong("averageLatencyMillis")))
                .append(" ms · max: ").append(Math.max(0, summary.optLong("maxLatencyMillis")))
                .append(" ms\n");
        text.append("Measured traffic: up ")
                .append(ServerStats.formatBytes(Math.max(0, summary.optLong("bytesUp"))))
                .append(" · down ")
                .append(ServerStats.formatBytes(Math.max(0, summary.optLong("bytesDown"))))
                .append('\n');
        text.append("Uptime: ").append(formatDuration(Math.max(0, summary.optLong("uptimeMillis"))));
        return text.toString();
    }

    static String connectionTitle(JSONObject record) {
        String ip = record.optString("ip", "unknown");
        String id = record.optString("id", "");
        return id.isEmpty() ? ip : ip + " · " + id;
    }

    static String connectionDetail(JSONObject record, boolean active) {
        String method = record.optString("method", "");
        String path = DiagnosticRedactor.sanitize(record.optString("path", ""));
        String request = method.isEmpty() && path.isEmpty() ? "awaiting request"
                : (method + " " + path).trim();
        StringBuilder text = new StringBuilder();
        text.append(request).append(" · ")
                .append(record.optBoolean("secure") ? "HTTPS" : "HTTP")
                .append(" · ")
                .append(Math.max(0, record.optLong("durationMillis"))).append(" ms\n");
        text.append("read ").append(ServerStats.formatBytes(Math.max(0, record.optLong("bytesIn"))))
                .append(" · wrote ").append(ServerStats.formatBytes(Math.max(0, record.optLong("bytesOut"))));
        if (!active) {
            int status = record.optInt("status");
            if (status > 0) text.append(" · HTTP ").append(status);
            String reason = DiagnosticRedactor.sanitize(record.optString("closeReason", ""));
            if (!reason.isEmpty()) text.append('\n').append(reason);
        }
        return text.toString();
    }

    static String connectionStatus(JSONObject record, boolean active) {
        if (record.optBoolean("blocked")) return "BLOCKED";
        if (active) return "ACTIVE";
        String state = record.optString("state", "closed");
        return state.toUpperCase(Locale.US);
    }

    static String formatHistoryDetail(JSONObject entry) {
        return "active " + Math.max(0, entry.optInt("activeCount"))
                + " · requests " + Math.max(0, entry.optLong("requestCount"))
                + " · errors " + Math.max(0, entry.optLong("errorCount"))
                + "\nup " + ServerStats.formatBytes(Math.max(0, entry.optLong("bytesUp")))
                + " · down " + ServerStats.formatBytes(Math.max(0, entry.optLong("bytesDown")));
    }

    static String formatTime(long millis) {
        if (millis <= 0) return "unknown";
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(millis));
    }

    private static String formatDuration(long millis) {
        if (millis <= 0) return "not running";
        long seconds = millis / 1000;
        return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m " + (seconds % 60) + "s";
    }
}
