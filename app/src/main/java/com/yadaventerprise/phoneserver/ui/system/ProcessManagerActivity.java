package com.yadaventerprise.phoneserver.ui.system;

import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.process.ManagedProcess;
import com.yadaventerprise.phoneserver.data.process.ManagedTask;
import com.yadaventerprise.phoneserver.data.process.ProcessManager;
import com.yadaventerprise.phoneserver.data.process.ProcessSnapshot;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.tasks.TaskHistoryEntry;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Native dashboard for PhoneServer-owned processes and scheduled tasks. */
public class ProcessManagerActivity extends AppCompatActivity {

    private TextView activeCountValue;
    private TextView runningTasksValue;
    private TextView cpuValue;
    private TextView ramValue;
    private TextView subtitleText;
    private TextView emptyTasksText;
    private TextView historyText;
    private EditText searchInput;
    private LinearLayout processList;
    private LinearLayout taskList;
    private final List<ManagedTask> allTasks = new ArrayList<ManagedTask>();
    private String statusFilter = "all";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_process_manager);

        activeCountValue = findViewById(R.id.active_count_value);
        runningTasksValue = findViewById(R.id.running_tasks_value);
        cpuValue = findViewById(R.id.cpu_value);
        ramValue = findViewById(R.id.ram_value);
        subtitleText = findViewById(R.id.subtitle_text);
        emptyTasksText = findViewById(R.id.empty_tasks_text);
        historyText = findViewById(R.id.history_text);
        searchInput = findViewById(R.id.search_input);
        processList = findViewById(R.id.process_list);
        taskList = findViewById(R.id.task_list);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
        bindFilters();
        searchInput.addTextChangedListener(new SimpleWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderTasks();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void bindFilters() {
        View.OnClickListener listener = v -> {
            if (v.getId() == R.id.filter_all) statusFilter = "all";
            else if (v.getId() == R.id.filter_running) statusFilter = ManagedTask.STATUS_RUNNING;
            else if (v.getId() == R.id.filter_queued) statusFilter = ManagedTask.STATUS_QUEUED;
            else if (v.getId() == R.id.filter_completed) statusFilter = ManagedTask.STATUS_COMPLETED;
            else if (v.getId() == R.id.filter_failed) statusFilter = ManagedTask.STATUS_FAILED;
            updateFilterStyles();
            renderTasks();
        };
        findViewById(R.id.filter_all).setOnClickListener(listener);
        findViewById(R.id.filter_running).setOnClickListener(listener);
        findViewById(R.id.filter_queued).setOnClickListener(listener);
        findViewById(R.id.filter_completed).setOnClickListener(listener);
        findViewById(R.id.filter_failed).setOnClickListener(listener);
        updateFilterStyles();
    }

    private void updateFilterStyles() {
        styleFilter(R.id.filter_all, "all".equals(statusFilter));
        styleFilter(R.id.filter_running, ManagedTask.STATUS_RUNNING.equals(statusFilter));
        styleFilter(R.id.filter_queued, ManagedTask.STATUS_QUEUED.equals(statusFilter));
        styleFilter(R.id.filter_completed, ManagedTask.STATUS_COMPLETED.equals(statusFilter));
        styleFilter(R.id.filter_failed, ManagedTask.STATUS_FAILED.equals(statusFilter));
    }

    private void styleFilter(int id, boolean selected) {
        TextView view = findViewById(id);
        view.setBackgroundResource(selected ? R.drawable.bg_home_tile : R.drawable.bg_pill_light);
        view.setTextColor(getColor(selected ? R.color.home_accent : R.color.home_text_secondary));
    }

    private void refresh() {
        subtitleText.setText("Loading PhoneServer processes…");
        new Thread(() -> {
            final ProcessSnapshot snapshot = ProcessManager.snapshot(getApplicationContext());
            final List<TaskHistoryEntry> history = ProcessManager.history(getApplicationContext(), 25);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                activeCountValue.setText(String.valueOf(snapshot.activeCount));
                runningTasksValue.setText(String.valueOf(snapshot.runningTaskCount));
                cpuValue.setText(snapshot.appCpuPercent + "%");
                ramValue.setText(snapshot.ramUsedPercent + "%");
                subtitleText.setText("App CPU/RAM · " + snapshot.processes.size() + " managed processes · "
                        + snapshot.queuedTaskCount + " queued task(s) · RAM "
                        + ServerStats.formatBytes(snapshot.ramUsedBytes) + " / "
                        + ServerStats.formatBytes(snapshot.ramTotalBytes));
                renderProcesses(snapshot.processes);
                allTasks.clear();
                allTasks.addAll(snapshot.tasks);
                renderTasks();
                historyText.setText(formatHistory(history));
            });
        }).start();
    }

    private void renderProcesses(List<ManagedProcess> processes) {
        processList.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final ManagedProcess process : processes) {
            View row = inflater.inflate(R.layout.item_managed_process, processList, false);
            ((TextView) row.findViewById(R.id.process_name)).setText(process.name);
            ((TextView) row.findViewById(R.id.process_type)).setText(process.type.toUpperCase(Locale.US));
            TextView status = row.findViewById(R.id.process_status);
            status.setText(process.status);
            styleStatus(status, process.status);
            String detail = process.detail;
            detail += "\nStarted: " + formatTime(process.startedAtMillis);
            detail += " · Last activity: " + formatTime(process.lastActivityMillis);
            ((TextView) row.findViewById(R.id.process_detail)).setText(detail);

            TextView start = row.findViewById(R.id.action_start);
            TextView stop = row.findViewById(R.id.action_stop);
            TextView restart = row.findViewById(R.id.action_restart);
            configureAction(start, process.supportsStart, "Start", v -> runProcessAction(process.id, "start"));
            configureAction(stop, process.supportsStop, "Stop", v -> runProcessAction(process.id, "stop"));
            configureAction(restart, process.supportsRestart, "Restart", v -> runProcessAction(process.id, "restart"));

            processList.addView(row);
        }
    }

    private void renderTasks() {
        taskList.removeAllViews();
        List<ManagedTask> filtered = ProcessManager.filterTasks(allTasks,
                searchInput.getText().toString(), statusFilter);
        emptyTasksText.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (final ManagedTask task : filtered) {
            View row = inflater.inflate(R.layout.item_managed_task, taskList, false);
            ((TextView) row.findViewById(R.id.task_name)).setText(task.name);
            TextView status = row.findViewById(R.id.task_status);
            status.setText(task.status);
            styleStatus(status, task.status);
            String detail = "Action: " + task.action
                    + "\nNext: " + formatTime(task.nextRunAtMillis)
                    + " · Last: " + formatTime(task.lastRunAtMillis);
            if (task.lastError != null && !task.lastError.trim().isEmpty()) {
                detail += "\nLast error: " + task.lastError;
            }
            ((TextView) row.findViewById(R.id.task_detail)).setText(detail);

            configureAction((TextView) row.findViewById(R.id.action_run), task.supportsRunNow, "Run now",
                    v -> runTaskAction(task.id, "run"));
            configureAction((TextView) row.findViewById(R.id.action_pause), task.supportsPause, "Pause",
                    v -> runTaskAction(task.id, "pause"));
            configureAction((TextView) row.findViewById(R.id.action_resume), task.supportsResume, "Resume",
                    v -> runTaskAction(task.id, "resume"));
            configureAction((TextView) row.findViewById(R.id.action_cancel), task.supportsCancel, "Cancel",
                    v -> runTaskAction(task.id, "cancel"));
            taskList.addView(row);
        }
    }

    private void configureAction(TextView view, boolean enabled, String label, View.OnClickListener listener) {
        view.setText(label);
        view.setAlpha(enabled ? 1f : 0.35f);
        view.setEnabled(enabled);
        view.setOnClickListener(enabled ? listener : null);
    }

    private void styleStatus(TextView view, String status) {
        int color = getColor(R.color.home_text_secondary);
        if (ManagedProcess.STATUS_RUNNING.equals(status) || ManagedTask.STATUS_COMPLETED.equals(status)) {
            color = getColor(R.color.home_accent);
        } else if (ManagedTask.STATUS_FAILED.equals(status) || "warning".equals(status) || "recovery_failed".equals(status)) {
            color = Color.parseColor("#D96C6C");
        } else if (ManagedTask.STATUS_RUNNING.equals(status) || ManagedTask.STATUS_RETRY.equals(status)
                || ManagedProcess.STATUS_SCHEDULED.equals(status)) {
            color = getColor(R.color.home_text_primary);
        }
        view.setTextColor(color);
    }

    private void runProcessAction(final String processId, final String action) {
        new Thread(() -> {
            try {
                if ("start".equals(action)) ProcessManager.startProcess(getApplicationContext(), processId);
                else if ("stop".equals(action)) ProcessManager.stopProcess(getApplicationContext(), processId);
                else if ("restart".equals(action)) ProcessManager.restartProcess(getApplicationContext(), processId);
                runOnUiThread(() -> {
                    Toast.makeText(this, "Process action: " + action, Toast.LENGTH_SHORT).show();
                    refresh();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Action failed", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void runTaskAction(final String taskId, final String action) {
        new Thread(() -> {
            try {
                if ("run".equals(action)) ProcessManager.runTaskNow(getApplicationContext(), taskId);
                else if ("pause".equals(action)) ProcessManager.pauseTask(getApplicationContext(), taskId);
                else if ("resume".equals(action)) ProcessManager.resumeTask(getApplicationContext(), taskId);
                else if ("cancel".equals(action)) ProcessManager.cancelTask(getApplicationContext(), taskId);
                runOnUiThread(() -> {
                    Toast.makeText(this, "Task action: " + action, Toast.LENGTH_SHORT).show();
                    refresh();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Task action failed", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "never";
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(millis));
    }

    private static String formatHistory(List<TaskHistoryEntry> history) {
        if (history == null || history.isEmpty()) return "No task executions yet.";
        StringBuilder builder = new StringBuilder();
        for (TaskHistoryEntry entry : history) {
            builder.append(formatTime(entry.time)).append(" · ")
                    .append(entry.taskName == null ? "task" : entry.taskName)
                    .append(entry.success ? " ✓" : (entry.retryScheduled ? " ↻" : " !"));
            if (entry.error != null && !entry.error.trim().isEmpty()) {
                builder.append("\n").append(entry.error);
            }
            builder.append("\n\n");
        }
        return builder.toString().trim();
    }

    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void afterTextChanged(Editable s) { }
    }
}
