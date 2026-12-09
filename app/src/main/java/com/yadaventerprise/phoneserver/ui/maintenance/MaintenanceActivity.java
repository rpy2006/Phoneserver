package com.yadaventerprise.phoneserver.ui.maintenance;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceHistoryStore;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceRunner;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceTask;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceTaskStore;
import com.yadaventerprise.phoneserver.service.MaintenanceScheduler;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MaintenanceActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView historyText;
    private LinearLayout taskList;
    private final android.os.Handler handler = new android.os.Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maintenance);
        statusText = findViewById(R.id.status_text);
        historyText = findViewById(R.id.history_text);
        taskList = findViewById(R.id.task_list);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void refresh() {
        final Context app = getApplicationContext();
        new Thread(() -> {
            final List<MaintenanceTask> tasks = MaintenanceTaskStore.get(app).all();
            // ensure next run times exist
            long now = System.currentTimeMillis();
            boolean changed = false;
            for (MaintenanceTask t : tasks) {
                if (t.enabled && t.nextRunAt <= 0 && !t.isManual() && !MaintenanceTask.SCHEDULE_CUSTOM.equals(t.scheduleType)) {
                    t.nextRunAt = MaintenanceScheduler.computeNextRunAt(t, now);
                    MaintenanceTaskStore.get(app).save(t); changed = true;
                }
            }
            if (changed) MaintenanceScheduler.scheduleNext(app);
            final List<MaintenanceHistoryStore.Entry> history = MaintenanceHistoryStore.get(app).list(null, 20);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                renderTasks(tasks);
                renderHistory(history);
                renderStatus(tasks);
            });
        }).start();
    }

    private void renderStatus(List<MaintenanceTask> tasks) {
        int enabled = 0; int running = 0; long next = Long.MAX_VALUE;
        for (MaintenanceTask t : tasks) {
            if (t.enabled) enabled++;
            if ("running".equals(t.lastStatus) || MaintenanceRunner.isRunning(t.id)) running++;
            if (t.enabled && t.nextRunAt > 0 && t.nextRunAt < next) next = t.nextRunAt;
        }
        String nextText = next == Long.MAX_VALUE ? "No scheduled run" : "Next run: " + fmt(next);
        statusText.setText(enabled + " task(s) enabled · " + running + " running\n" + nextText
                + "\nTasks run off the main thread. User files are not deleted by maintenance.");
    }

    private void renderTasks(List<MaintenanceTask> tasks) {
        taskList.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final MaintenanceTask t : tasks) {
            android.view.View row = inflater.inflate(R.layout.item_maintenance_task, taskList, false);
            ((TextView) row.findViewById(R.id.task_name)).setText(t.name);
            ((TextView) row.findViewById(R.id.task_meta)).setText(scheduleLabel(t));

            Switch enabled = row.findViewById(R.id.task_enabled);
            enabled.setOnCheckedChangeListener(null);
            enabled.setChecked(t.enabled);
            enabled.setOnCheckedChangeListener((b, checked) -> {
                t.enabled = checked;
                if (checked) t.nextRunAt = MaintenanceScheduler.computeNextRunAt(t, System.currentTimeMillis());
                else if (t.isManual()) t.nextRunAt = 0;
                MaintenanceTaskStore.get(getApplicationContext()).save(t);
                MaintenanceScheduler.scheduleNext(getApplicationContext());
                refresh();
            });

            String status = "Last run: " + (t.lastRunAt > 0 ? fmt(t.lastRunAt) : "never");
            String state = t.lastStatus == null ? "" : t.lastStatus;
            if (!state.isEmpty()) status += " · " + state;
            if (t.lastDurationMs > 0) status += " · " + t.lastDurationMs + " ms";
            status += "\nNext run: " + ((t.enabled && t.nextRunAt > 0) ? fmt(t.nextRunAt) : (t.isManual() ? "manual only" : "disabled"));
            ((TextView) row.findViewById(R.id.task_status)).setText(status);

            TextView details = row.findViewById(R.id.task_details);
            String detailText = "";
            if (t.lastDetails != null && !t.lastDetails.trim().isEmpty()) detailText = t.lastDetails;
            if (t.lastError != null && !t.lastError.trim().isEmpty()) {
                detailText = (detailText.isEmpty() ? "" : detailText + "\n") + "Error: " + t.lastError;
            }
            if (!detailText.isEmpty()) { details.setVisibility(android.view.View.VISIBLE); details.setText(detailText); }

            row.findViewById(R.id.run_button).setOnClickListener(v -> runNow(t));
            row.findViewById(R.id.schedule_button).setOnClickListener(v -> editSchedule(t));
            taskList.addView(row);
        }
    }

    private void renderHistory(List<MaintenanceHistoryStore.Entry> history) {
        if (history.isEmpty()) { historyText.setText("No maintenance history yet."); return; }
        StringBuilder b = new StringBuilder();
        for (MaintenanceHistoryStore.Entry e : history) {
            b.append(fmt(e.time)).append("  ").append(e.success ? "OK" : "FAILED")
                    .append("  ").append(e.taskName == null ? "" : e.taskName)
                    .append("  (").append(e.durationMs).append(" ms)");
            if (e.details != null && !e.details.trim().isEmpty()) b.append("\n  ").append(e.details);
            if (!e.success && e.error != null && !e.error.trim().isEmpty()) b.append("\n  Error: ").append(e.error);
            b.append("\n\n");
        }
        historyText.setText(b.toString().trim());
    }

    private void runNow(final MaintenanceTask t) {
        if (MaintenanceRunner.isRunning(t.id)) {
            Toast.makeText(this, "Task is already running", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Running: " + t.name, Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(() -> {
            MaintenanceRunner.runNow(app, t.id);
            MaintenanceScheduler.scheduleNext(app);
            runOnUiThread(this::refresh);
        }, "PhoneServer-Maintenance-Manual").start();
        handler.postDelayed(this::refresh, 1000);
    }

    private void editSchedule(final MaintenanceTask t) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, 0);

        final Spinner schedule = new Spinner(this);
        final String[] types = {MaintenanceTask.SCHEDULE_MANUAL, MaintenanceTask.SCHEDULE_DAILY, MaintenanceTask.SCHEDULE_WEEKLY, MaintenanceTask.SCHEDULE_MONTHLY, MaintenanceTask.SCHEDULE_CUSTOM};
        final String[] labels = {"Manual only", "Daily", "Weekly", "Monthly", "Custom date/time"};
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        schedule.setAdapter(adapter);
        int sel = 0; for (int i = 0; i < types.length; i++) if (types[i].equals(t.scheduleType)) sel = i;
        schedule.setSelection(sel);
        root.addView(schedule);

        final EditText time = new EditText(this); time.setHint("Time HH:mm (24h)"); time.setSingleLine(true);
        time.setText(String.format(Locale.US, "%02d:%02d", t.hour, t.minute)); root.addView(time);
        final EditText dayOfWeek = new EditText(this); dayOfWeek.setHint("Day of week 1=Sun..7=Sat"); dayOfWeek.setSingleLine(true);
        dayOfWeek.setText(String.valueOf(t.dayOfWeek)); root.addView(dayOfWeek);
        final EditText dayOfMonth = new EditText(this); dayOfMonth.setHint("Day of month 1-28"); dayOfMonth.setSingleLine(true);
        dayOfMonth.setText(String.valueOf(t.dayOfMonth)); root.addView(dayOfMonth);
        final EditText custom = new EditText(this); custom.setHint("Custom: yyyy-MM-dd HH:mm"); custom.setSingleLine(true);
        if (t.customAtMillis > 0) custom.setText(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(t.customAtMillis)));
        root.addView(custom);

        new AlertDialog.Builder(this)
                .setTitle("Schedule: " + t.name)
                .setView(root)
                .setPositiveButton("Save", (d, w) -> {
                    t.scheduleType = types[Math.max(0, schedule.getSelectedItemPosition())];
                    parseTime(time.getText().toString().trim(), t);
                    t.dayOfWeek = clamp(intVal(dayOfWeek.getText().toString().trim(), t.dayOfWeek), 1, 7);
                    t.dayOfMonth = clamp(intVal(dayOfMonth.getText().toString().trim(), t.dayOfMonth), 1, 28);
                    t.customAtMillis = parseCustom(custom.getText().toString().trim());
                    t.nextRunAt = t.enabled ? MaintenanceScheduler.computeNextRunAt(t, System.currentTimeMillis()) : 0;
                    if (t.isManual()) t.nextRunAt = 0;
                    MaintenanceTaskStore.get(getApplicationContext()).save(t);
                    MaintenanceScheduler.scheduleNext(getApplicationContext());
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void parseTime(String v, MaintenanceTask t) {
        try {
            String[] p = v.split(":");
            if (p.length == 2) { t.hour = clamp(Integer.parseInt(p[0].trim()), 0, 23); t.minute = clamp(Integer.parseInt(p[1].trim()), 0, 59); }
        } catch (Exception ignored) {}
    }
    private long parseCustom(String v) {
        if (v == null || v.isEmpty()) return 0;
        try { return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(v).getTime(); } catch (Exception e) { return 0; }
    }
    private int intVal(String v, int def) { try { return Integer.parseInt(v); } catch (Exception e) { return def; } }
    private int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String fmt(long t) { return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(t)); }
    private String scheduleLabel(MaintenanceTask t) {
        if (t == null) return "";
        String s = t.scheduleType;
        if (MaintenanceTask.SCHEDULE_DAILY.equals(s)) return "Daily at " + String.format(Locale.US, "%02d:%02d", t.hour, t.minute);
        if (MaintenanceTask.SCHEDULE_WEEKLY.equals(s)) return "Weekly (day " + t.dayOfWeek + ") at " + String.format(Locale.US, "%02d:%02d", t.hour, t.minute);
        if (MaintenanceTask.SCHEDULE_MONTHLY.equals(s)) return "Monthly (day " + t.dayOfMonth + ") at " + String.format(Locale.US, "%02d:%02d", t.hour, t.minute);
        if (MaintenanceTask.SCHEDULE_CUSTOM.equals(s)) return "Custom" + (t.customAtMillis > 0 ? ": " + fmt(t.customAtMillis) : "");
        return "Manual only";
    }
}
