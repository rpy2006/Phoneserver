package com.yadaventerprise.phoneserver.ui.security;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.AuditExportService;
import java.io.File;
import java.util.List;
import org.json.JSONObject;

/** Generates redacted audit reports from the existing security stores. */
public class AuditReportsActivity extends AppCompatActivity {

    private TextView summaryText;
    private TextView emptyText;
    private LinearLayout reportsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_audit_reports);

        summaryText = findViewById(R.id.audit_summary_text);
        emptyText = findViewById(R.id.audit_reports_empty);
        reportsContainer = findViewById(R.id.audit_reports_container);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.export_button).setOnClickListener(v -> generate());
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void generate() {
        new Thread(() -> {
            final File file = AuditExportService.write(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (file == null) {
                    Toast.makeText(this, "Could not generate report", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Redacted report saved", Toast.LENGTH_SHORT).show();
                    render();
                }
            });
        }).start();
    }

    private void render() {
        new Thread(() -> {
            final JSONObject report = AuditExportService.build(getApplicationContext());
            final List<File> files = AuditExportService.list(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                try {
                    JSONObject summary = report.getJSONObject("summary");
                    summaryText.setText("File operations: " + summary.getInt("fileOperations")
                            + " (allowed " + summary.getInt("fileOperationsAllowed")
                            + ", denied " + summary.getInt("fileOperationsDenied") + ")\n"
                            + "Security events: " + summary.getInt("securityEvents")
                            + " · high severity: " + summary.getInt("highSeverityEvents") + "\n"
                            + "Remote audit entries: " + summary.getInt("remoteAuditEntries"));
                } catch (Exception e) {
                    summaryText.setText("No audit data available yet.");
                }
                emptyText.setVisibility(files.isEmpty()
                        ? android.view.View.VISIBLE : android.view.View.GONE);
                reportsContainer.removeAllViews();
                for (File file : files) {
                    TextView row = new TextView(this);
                    row.setText(file.getName() + " · " + file.length() + " bytes");
                    row.setTextColor(getResources().getColor(R.color.home_text_secondary));
                    row.setTextSize(12f);
                    row.setGravity(Gravity.START);
                    row.setPadding(0, 8, 0, 8);
                    reportsContainer.addView(row);
                }
            });
        }).start();
    }
}
