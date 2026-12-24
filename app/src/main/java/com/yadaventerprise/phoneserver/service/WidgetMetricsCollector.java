package com.yadaventerprise.phoneserver.service;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMetricSample;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMonitorStore;
import com.yadaventerprise.phoneserver.data.stats.DeviceStats;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.data.transfer.TransferStore;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight, event-driven sampler for the home-screen widget.
 *
 * All values come from real Android/repository readings: ActivityManager for RAM,
 * TrafficStats for device-wide traffic, ServerStats for PhoneServer traffic,
 * TransferStore for active transfers, and ServerService for uptime.
 *
 * Samples are throttled to {@link WidgetMonitorStore#MIN_SAMPLE_INTERVAL_MS} and
 * bounded to {@link WidgetMonitorStore#MAX_SAMPLES}; there is no polling loop here.
 */
public final class WidgetMetricsCollector {

    private WidgetMetricsCollector() {
    }

    public static WidgetMetricSample collect(Context context) {
        if (context == null) return new WidgetMetricSample();
        Context app = context.getApplicationContext();
        WidgetMonitorStore store = WidgetMonitorStore.get(app);
        WidgetMonitorStore.State state = store.load();
        long now = SystemClock.elapsedRealtime();

        if (state.lastSampleElapsed > 0
                && now - state.lastSampleElapsed < WidgetMonitorStore.MIN_SAMPLE_INTERVAL_MS
                && !state.samples.isEmpty()) {
            return state.samples.get(state.samples.size() - 1);
        }

        WidgetMetricSample sample = new WidgetMetricSample();
        sample.time = now;
        readRam(app, sample);

        boolean windowOk = state.lastSampleElapsed > 0
                && now - state.lastSampleElapsed >= WidgetMonitorStore.MIN_SAMPLE_INTERVAL_MS
                && now - state.lastSampleElapsed <= WidgetMonitorStore.MAX_RATE_WINDOW_MS;

        DeviceStats.NetworkReading device = DeviceStats.getNetworkReading();
        if (windowOk && device.supported
                && state.lastDeviceRxBytes >= 0 && state.lastDeviceTxBytes >= 0
                && device.rxBytes >= state.lastDeviceRxBytes
                && device.txBytes >= state.lastDeviceTxBytes) {
            long dt = now - state.lastSampleElapsed;
            sample.deviceRxBps = computeRate(state.lastDeviceRxBytes, device.rxBytes, dt);
            sample.deviceTxBps = computeRate(state.lastDeviceTxBytes, device.txBytes, dt);
            sample.deviceRateSupported = true;
        }
        state.lastDeviceRxBytes = device.supported ? device.rxBytes : -1;
        state.lastDeviceTxBytes = device.supported ? device.txBytes : -1;

        boolean running = ServerService.isServerRunning();
        long serverUp = ServerStats.get().getBytesUp();
        long serverDown = ServerStats.get().getBytesDown();
        if (running && windowOk
                && state.lastServerUpBytes >= 0 && state.lastServerDownBytes >= 0
                && serverUp >= state.lastServerUpBytes
                && serverDown >= state.lastServerDownBytes) {
            long dt = now - state.lastSampleElapsed;
            sample.serverUpBps = computeRate(state.lastServerUpBytes, serverUp, dt);
            sample.serverDownBps = computeRate(state.lastServerDownBytes, serverDown, dt);
            sample.serverRateSupported = true;
        }
        // ServerStats resets on server start; dropping the baseline prevents bogus rates.
        state.lastServerUpBytes = running ? serverUp : -1;
        state.lastServerDownBytes = running ? serverDown : -1;

        sample.activeClients = running ? ServerStats.get().getActiveClientCount() : 0;
        sample.uptimeMillis = ServerService.getUptimeMillis();
        readTransfers(app, sample);

        state.lastSampleElapsed = now;
        state.samples.add(sample);
        while (state.samples.size() > WidgetMonitorStore.MAX_SAMPLES) {
            state.samples.remove(0);
        }
        store.save(state);
        return sample;
    }

    /** Bytes/second between two cumulative byte readings over {@code deltaMs}. */
    static long computeRate(long previousBytes, long currentBytes, long deltaMs) {
        if (deltaMs <= 0 || currentBytes < previousBytes) return 0;
        return ((currentBytes - previousBytes) * 1000L) / deltaMs;
    }

    public static List<WidgetMetricSample> history(Context context, int limit) {
        if (context == null) return new java.util.ArrayList<>();
        List<WidgetMetricSample> all = WidgetMonitorStore.get(context).load().samples;
        int count = Math.max(0, Math.min(limit, all.size()));
        return new java.util.ArrayList<>(all.subList(all.size() - count, all.size()));
    }

    public static WidgetMetricSample latest(Context context) {
        List<WidgetMetricSample> samples = history(context, 1);
        return samples.isEmpty() ? null : samples.get(0);
    }

    public static String formatRate(long bytesPerSec, boolean supported) {
        if (!supported || bytesPerSec < 0) return "Unavailable";
        if (bytesPerSec >= 1024L * 1024) {
            return String.format(Locale.US, "%.2f MB/s", bytesPerSec / (1024.0 * 1024));
        }
        if (bytesPerSec >= 1024L) {
            return String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024.0);
        }
        return bytesPerSec + " B/s";
    }

    public static String formatMemory(long bytes) {
        if (bytes < 0) return "Unavailable";
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024));
        }
        if (bytes >= 1024L * 1024) {
            return String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024));
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    public static String formatUptime(long millis) {
        if (millis <= 0) return "0m";
        long seconds = millis / 1000L;
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m";
    }

    private static void readRam(Context app, WidgetMetricSample sample) {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            if (info.totalMem <= 0) return;
            long total = info.totalMem;
            long available = Math.max(0, Math.min(total, info.availMem));
            long used = Math.max(0, total - available);
            sample.ramAvailable = true;
            sample.ramTotalBytes = total;
            sample.ramUsedBytes = used;
            sample.ramPercent = (int) Math.min(100, (used * 100L) / total);
        } catch (RuntimeException ignored) {
            sample.ramAvailable = false;
        }
    }

    private static void readTransfers(Context app, WidgetMetricSample sample) {
        try {
            List<TransferRecord> records = TransferStore.get(app).list();
            int active = 0;
            String first = "";
            for (TransferRecord r : records) {
                if (r == null) continue;
                if (TransferRecord.STATUS_RUNNING.equals(r.status)
                        || TransferRecord.STATUS_QUEUED.equals(r.status)) {
                    active++;
                    if (first.isEmpty()) {
                        String name = SystemLogSanitizer.sanitize(r.name == null ? "" : r.name);
                        name = name.replace('\n', ' ').replace('\r', ' ').trim();
                        if (name.length() > 36) name = name.substring(0, 35) + '\u2026';
                        first = name;
                    }
                }
            }
            sample.activeTransfers = active;
            sample.transferSummary = first;
        } catch (RuntimeException ignored) {
            sample.activeTransfers = 0;
            sample.transferSummary = "";
        }
    }
}
