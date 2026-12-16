package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.network.http.NetworkApi;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs real, bounded network checks off the UI thread and shows observed results. */
public class NetworkDiagnosticsActivity extends AppCompatActivity {

    private EditText targetInput;
    private EditText portInput;
    private EditText httpUrlInput;
    private TextView statusText;
    private LinearLayout resultsContainer;
    private volatile boolean running;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_network_diagnostics);

        targetInput = findViewById(R.id.input_target);
        portInput = findViewById(R.id.input_port);
        httpUrlInput = findViewById(R.id.input_http_url);
        statusText = findViewById(R.id.diagnostics_status_text);
        resultsContainer = findViewById(R.id.diagnostic_results);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.run_checks_button).setOnClickListener(v -> runChecks());
    }

    private void runChecks() {
        if (running) return;
        String target = text(targetInput, "127.0.0.1");
        String url = text(httpUrlInput, "http://127.0.0.1:8080/status");
        int port;
        try {
            port = Integer.parseInt(text(portInput, "8080"));
        } catch (NumberFormatException e) {
            portInput.setError("Use a port between 1 and 65535");
            return;
        }
        if (port < 1 || port > 65535) {
            portInput.setError("Use a port between 1 and 65535");
            return;
        }
        portInput.setError(null);

        running = true;
        statusText.setText("Running DNS, ping, port, HTTP and connectivity checks…");
        resultsContainer.removeAllViews();

        new Thread(() -> {
            JSONArray results;
            String error = "";
            try {
                JSONObject body = new JSONObject();
                body.put("type", "all");
                body.put("target", target);
                body.put("port", port);
                body.put("httpUrl", url);
                results = NetworkApi.runDiagnostics(getApplicationContext(), body);
            } catch (Exception e) {
                results = new JSONArray();
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final JSONArray finalResults = results;
            final String finalError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    running = false;
                    return;
                }
                if (!finalError.isEmpty()) {
                    statusText.setText("Checks failed: " + finalError);
                } else {
                    statusText.setText(formatSummary(finalResults));
                }
                renderResults(finalResults);
                running = false;
            });
        }, "AdvancedNetworking-Diagnostics").start();
    }

    private void renderResults(JSONArray results) {
        resultsContainer.removeAllViews();
        for (int i = 0; i < results.length(); i++) {
            JSONObject result = results.optJSONObject(i);
            if (result == null) continue;
            ViewGroup row = (ViewGroup) getLayoutInflater().inflate(
                    R.layout.item_network_diagnostic, resultsContainer, false);
            ((TextView) row.findViewById(R.id.diagnostic_title)).setText(
                    title(result));
            ((TextView) row.findViewById(R.id.diagnostic_detail)).setText(
                    formatResult(result));
            TextView status = row.findViewById(R.id.diagnostic_status);
            String state = result.optString("status", "error");
            status.setText(state.toUpperCase(Locale.US));
            int color = "pass".equals(state) ? R.color.home_accent : R.color.offline_red;
            status.setTextColor(ContextCompat.getColor(this, color));
            resultsContainer.addView(row);
        }
    }

    static String title(JSONObject result) {
        String type = result.optString("type", "check");
        String target = result.optString("target", "");
        if (type.isEmpty()) return "Check";
        return type.toUpperCase(Locale.US) + (target.isEmpty() ? "" : " · " + target);
    }

    static String formatResult(JSONObject result) {
        String status = result.optString("status", "error");
        StringBuilder text = new StringBuilder();
        text.append(status.toUpperCase(Locale.US)).append(" · ")
                .append(Math.max(0, result.optLong("durationMillis"))).append(" ms");
        String detail = result.optString("detail", "");
        String error = result.optString("error", "");
        if (!detail.isEmpty()) text.append('\n').append(detail);
        if (!error.isEmpty()) text.append('\n').append(error);
        return text.toString();
    }

    static String formatSummary(JSONArray results) {
        int pass = 0;
        int fail = 0;
        int error = 0;
        long checkedAt = 0;
        long totalMillis = 0;
        for (int i = 0; i < results.length(); i++) {
            JSONObject result = results.optJSONObject(i);
            if (result == null) continue;
            String status = result.optString("status", "error");
            if ("pass".equals(status)) pass++;
            else if ("fail".equals(status)) fail++;
            else error++;
            checkedAt = Math.max(checkedAt, result.optLong("checkedAt"));
            totalMillis += Math.max(0, result.optLong("durationMillis"));
        }
        if (results.length() == 0) return "No results were produced.";
        return results.length() + " checks · " + pass + " pass · " + fail + " fail · "
                + error + " error\nFinished " + formatTime(checkedAt)
                + " · " + totalMillis + " ms of measured check time";
    }

    private static String text(EditText field, String fallback) {
        if (field == null) return fallback;
        String value = field.getText() == null ? "" : field.getText().toString().trim();
        return value.isEmpty() ? fallback : value;
    }

    static String formatTime(long millis) {
        if (millis <= 0) return "just now";
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date(millis));
    }
}
