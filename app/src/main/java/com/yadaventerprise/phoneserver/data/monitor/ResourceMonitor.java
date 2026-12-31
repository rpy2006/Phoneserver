package com.yadaventerprise.phoneserver.data.monitor;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Debug;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import com.yadaventerprise.phoneserver.data.stats.DeviceStats;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.RandomAccessFile;
import java.util.Locale;

public final class ResourceMonitor {

    private static long lastTotalCpu = -1;
    private static long lastIdleCpu = -1;
    private static long lastRxBytes = -1;
    private static long lastTxBytes = -1;
    private static long lastNetSampleAt = 0;
    private static long lastAppCpuTime = -1;
    private static long lastAppCpuAt = 0;
    private static long lastServerBytesUp = -1;
    private static long lastServerBytesDown = -1;
    private static long lastServerRequestCount = -1;
    private static long lastServerSampleAt = 0;

    private ResourceMonitor() {
    }

    public static synchronized ResourceSample sample(Context context) {
        Context app = context.getApplicationContext();
        ResourceSample s = new ResourceSample();
        s.time = System.currentTimeMillis();
        readCpu(s);
        readMemory(app, s);
        readStorage(app, s);
        readBattery(app, s);
        readNetwork(app, s);
        readServerMetrics(s);
        return s;
    }

    private static void readCpu(ResourceSample s) {
        s.cpuLoad1m = -1f;
        try {
            String line = readFirstLine("/proc/loadavg");
            if (line != null) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length > 0) s.cpuLoad1m = Float.parseFloat(parts[0]);
            }
        } catch (Throwable ignored) {
            s.cpuLoad1m = -1f;
        }

        s.appCpuPercent = Math.max(0, Math.min(100, readAppCpuPercent()));
        int percent = readSystemCpuPercent();
        if (percent >= 0) {
            s.cpuSource = "Device (measured /proc/stat)";
        } else {
            percent = s.appCpuPercent;
            s.cpuSource = "PhoneServer process (device CPU blocked)";
        }
        s.cpuPercent = Math.max(0, Math.min(100, percent));
    }

    /** CPU percent of this app's process only, since the previous sample. */
    private static int readAppCpuPercent() {
        try {
            long now = SystemClock.elapsedRealtime();
            long cpuTime = Process.getElapsedCpuTime();
            int percent = 0;
            if (lastAppCpuTime >= 0 && now > lastAppCpuAt) {
                long deltaCpu = Math.max(0, cpuTime - lastAppCpuTime);
                long deltaWall = now - lastAppCpuAt;
                int cores = Math.max(Runtime.getRuntime().availableProcessors(), 1);
                percent = (int) ((deltaCpu * 100L) / (deltaWall * cores));
            }
            lastAppCpuTime = cpuTime;
            lastAppCpuAt = now;
            return percent;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void readServerMetrics(ResourceSample s) {
        ServerStats stats = ServerStats.get();
        s.serverRunning = ServerService.isServerRunning();
        s.serverBytesUp = Math.max(0, stats.getBytesUp());
        s.serverBytesDown = Math.max(0, stats.getBytesDown());
        s.serverApiBytes = Math.max(0, stats.getApiBytesUp() + stats.getApiBytesDown());
        s.serverFileBytes = Math.max(0, stats.getFileBytesUp() + stats.getFileBytesDown());
        s.serverOtherBytes = Math.max(0, stats.getOtherBytesUp() + stats.getOtherBytesDown());
        s.serverRequestCount = Math.max(0, stats.getRequestCount());
        s.serverSuccessCount = Math.max(0, stats.getSuccessCount());
        s.serverErrorCount = Math.max(0, stats.getErrorCount());
        s.server4xxCount = Math.max(0, stats.getClientErrorCount());
        s.server5xxCount = Math.max(0, stats.getServerErrorCount());
        s.serverBlockedCount = Math.max(0, stats.getBlockedCount());
        s.serverAvgLatencyMillis = Math.max(0, stats.getAverageLatencyMillis());

        long now = SystemClock.elapsedRealtime();
        if (s.serverRunning && lastServerBytesUp >= 0 && lastServerBytesDown >= 0
                && s.serverBytesUp >= lastServerBytesUp && s.serverBytesDown >= lastServerBytesDown) {
            s.serverBytesUpDelta = s.serverBytesUp - lastServerBytesUp;
            s.serverBytesDownDelta = s.serverBytesDown - lastServerBytesDown;
            if (lastServerRequestCount >= 0 && lastServerSampleAt > 0 && now > lastServerSampleAt) {
                long requestDelta = Math.max(0, s.serverRequestCount - lastServerRequestCount);
                s.serverRequestsPerMinute = (requestDelta * 60000.0) / (now - lastServerSampleAt);
            }
        }
        // A server restart resets the counters; dropping the baseline avoids bogus deltas.
        lastServerBytesUp = s.serverRunning ? s.serverBytesUp : -1;
        lastServerBytesDown = s.serverRunning ? s.serverBytesDown : -1;
        lastServerRequestCount = s.serverRunning ? s.serverRequestCount : -1;
        lastServerSampleAt = s.serverRunning ? now : 0;
    }

    private static int readSystemCpuPercent() {
        try {
            String line = readFirstLine("/proc/stat");
            if (line == null || !line.startsWith("cpu ")) return -1;
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 8) return -1;
            long user = parseLong(parts[1]);
            long nice = parseLong(parts[2]);
            long system = parseLong(parts[3]);
            long idle = parseLong(parts[4]);
            long iowait = parseLong(parts[5]);
            long irq = parseLong(parts[6]);
            long softirq = parseLong(parts[7]);
            long steal = parts.length > 8 ? parseLong(parts[8]) : 0;
            long total = user + nice + system + idle + iowait + irq + softirq + steal;
            long idleAll = idle + iowait;
            if (lastTotalCpu < 0 || total <= lastTotalCpu) {
                lastTotalCpu = total;
                lastIdleCpu = idleAll;
                return -1; // first sample
            }
            long totalDelta = total - lastTotalCpu;
            long idleDelta = idleAll - lastIdleCpu;
            lastTotalCpu = total;
            lastIdleCpu = idleAll;
            if (totalDelta <= 0) return -1;
            long used = Math.max(0, totalDelta - Math.max(0, idleDelta));
            return (int) ((used * 100L) / totalDelta);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void readMemory(Context app, ResourceSample s) {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.ramTotalBytes = mi.totalMem;
            s.ramAvailableBytes = mi.availMem;
            s.ramUsedBytes = Math.max(0, mi.totalMem - mi.availMem);
            s.ramPercent = mi.totalMem > 0 ? (int) ((s.ramUsedBytes * 100L) / mi.totalMem) : 0;
        } catch (Throwable ignored) {
        }
        try {
            Debug.MemoryInfo dmi = new Debug.MemoryInfo();
            Debug.getMemoryInfo(dmi);
            // totalPss is in kB
            s.appMemoryBytes = Math.max(0, dmi.getTotalPss()) * 1024L;
        } catch (Throwable t) {
            try {
                s.appMemoryBytes = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void readStorage(Context app, ResourceSample s) {
        try {
            File root = ContentStore.getDataRoot(app);
            long total = root.getTotalSpace();
            long free = root.getUsableSpace();
            long used = Math.max(0, total - free);
            s.storageTotalBytes = total;
            s.storageAvailableBytes = free;
            s.storageUsedBytes = used;
            s.storagePercent = total > 0 ? (int) ((used * 100L) / total) : 0;
            s.phoneServerBytes = safeFolderSize(root, 2, 2500);
        } catch (Throwable ignored) {
        }
    }

    public static long safeFolderSize(File dir, int depth, int maxFiles) {
        if (dir == null || !dir.exists() || depth < 0 || maxFiles <= 0) return 0;
        long total = 0;
        File[] children = dir.listFiles();
        if (children == null) return dir.isFile() ? dir.length() : 0;
        int seen = 0;
        for (File child : children) {
            if (seen++ >= maxFiles) break;
            if (child == null) continue;
            try {
                if (child.isFile()) total += Math.max(0, child.length());
                else if (child.isDirectory()) total += safeFolderSize(child, depth - 1, maxFiles - seen);
            } catch (Throwable ignored) {
            }
        }
        return total;
    }

    private static void readBattery(Context app, ResourceSample s) {
        s.batteryPercent = -1;
        s.batteryTempC = Float.NaN;
        s.thermalStatus = "Unavailable";
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent intent = app.registerReceiver(null, filter);
            if (intent != null) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) s.batteryPercent = (int) ((level * 100f) / scale);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                s.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                int tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                if (tempTenths != Integer.MIN_VALUE) s.batteryTempC = tempTenths / 10f;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    int t = pm.getCurrentThermalStatus();
                    s.thermalStatus = thermalLabel(t);
                }
            } else {
                s.thermalStatus = "Not supported";
            }
        } catch (Throwable ignored) {
            s.thermalStatus = "Unavailable";
        }
    }

    public static String thermalLabel(int status) {
        switch (status) {
            case 0: return "None";
            case 1: return "Light";
            case 2: return "Moderate";
            case 3: return "Severe";
            case 4: return "Critical";
            case 5: return "Emergency";
            case 6: return "Shutdown";
            default: return "Unknown";
        }
    }

    private static void readNetwork(Context app, ResourceSample s) {
        s.activeConnections = ServerStats.get().getActiveClientCount();
        DeviceStats.NetworkReading nr = DeviceStats.getNetworkReading();
        s.rxBytes = nr.supported ? nr.rxBytes : -1;
        s.txBytes = nr.supported ? nr.txBytes : -1;
        long now = SystemClock.elapsedRealtime();
        if (nr.supported && lastRxBytes >= 0 && lastTxBytes >= 0 && lastNetSampleAt > 0) {
            long dt = Math.max(1, now - lastNetSampleAt);
            s.rxBps = Math.max(0, ((nr.rxBytes - lastRxBytes) * 1000L) / dt);
            s.txBps = Math.max(0, ((nr.txBytes - lastTxBytes) * 1000L) / dt);
        } else {
            s.rxBps = 0;
            s.txBps = 0;
        }
        if (nr.supported) {
            lastRxBytes = nr.rxBytes;
            lastTxBytes = nr.txBytes;
            lastNetSampleAt = now;
        }
        readConnectivity(app, s);
    }

    private static void readConnectivity(Context app, ResourceSample s) {
        s.networkType = "Unavailable";
        s.connected = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = cm.getActiveNetwork();
                if (network == null) { s.networkType = "Disconnected"; return; }
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps == null) { s.networkType = "Disconnected"; return; }
                s.connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) s.networkType = "Wi-Fi";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) s.networkType = "Cellular";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) s.networkType = "Ethernet";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) s.networkType = "VPN";
                else s.networkType = s.connected ? "Connected" : "Disconnected";
            } else {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.isConnected()) {
                    s.connected = true;
                    s.networkType = ni.getTypeName();
                } else {
                    s.networkType = "Disconnected";
                }
            }
        } catch (Throwable ignored) {
            s.networkType = "Unavailable";
        }
    }

    private static String readFirstLine(String path) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            return br.readLine();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0; }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "Unavailable";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    public static String formatRate(long bytesPerSec) {
        if (bytesPerSec < 0) return "Unavailable";
        return formatBytes(bytesPerSec) + "/s";
    }

    public static void resetNetworkBaseline() {
        lastRxBytes = -1;
        lastTxBytes = -1;
        lastNetSampleAt = 0;
    }

    public static synchronized void resetServerBaseline() {
        lastServerBytesUp = -1;
        lastServerBytesDown = -1;
        lastServerRequestCount = -1;
        lastServerSampleAt = 0;
    }
}
