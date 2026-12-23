package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorState;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Observes network availability changes and (optionally) requests a bounded
 * server restart when connectivity returns. Best-effort only; never changes
 * system settings and never promises guaranteed reconnection.
 */
public final class NetworkMonitor {

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static volatile ConnectivityManager.NetworkCallback callback;
    private static final Object LOCK = new Object();

    private NetworkMonitor() {
    }

    public static void start(Context context) {
        Context app = context.getApplicationContext();
        AutomationSettings settings = AutomationSettingsStore.get(app).get();
        if (!settings.networkMonitoringEnabled) {
            stop(app);
            return;
        }
        synchronized (LOCK) {
            if (REGISTERED.get()) return;
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    handleChange(app, "available");
                }

                @Override
                public void onLost(Network network) {
                    handleChange(app, "lost");
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    // A capabilities change often means Wi-Fi/cellular switched; record type.
                    recordTypeOnly(app, caps);
                }
            };
            try {
                cm.registerDefaultNetworkCallback(cb);
                callback = cb;
                REGISTERED.set(true);
                recordCurrentSnapshot(app, "unknown");
            } catch (Exception e) {
                Log.w("NetworkMonitor", "could not register network callback", e);
                callback = null;
                REGISTERED.set(false);
            }
        }
    }

    public static void stop(Context context) {
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            ConnectivityManager.NetworkCallback cb = callback;
            if (cm != null && cb != null) {
                try { cm.unregisterNetworkCallback(cb); } catch (Exception ignored) { }
            }
            callback = null;
            REGISTERED.set(false);
        }
    }

    public static boolean isRegistered() {
        return REGISTERED.get();
    }

    static void handleChange(Context context, String status) {
        Context app = context.getApplicationContext();
        AutomationSettings settings = AutomationSettingsStore.get(app).get();
        NetworkMonitorStateStore store = NetworkMonitorStateStore.get(app);
        NetworkMonitorState state = store.get();
        state.lastNetworkStatus = status;
        state.lastNetworkType = describeCurrentNetwork(app);
        state.lastChangeMillis = System.currentTimeMillis();
        store.save(state);

        if (!settings.networkMonitoringEnabled) return;
        if (!"available".equals(status)) return;
        if (!settings.autoReconnectEnabled) return;
        if (!ContentStore.getServerDesiredRunning(app)) return;
        if (ServerService.isServerRunning()) {
            // Server is up; clear paused/error state so future outages can retry.
            NetworkMonitorState s2 = store.get();
            if (s2.reconnectPaused || s2.reconnectAttemptCount != 0 || s2.reconnectFailureCount != 0) {
                s2.reconnectPaused = false;
                s2.reconnectAttemptCount = 0;
                s2.lastReconnectError = "";
                store.save(s2);
            }
            ServerForegroundNotification.updateRunningIfPossible(app);
            return;
        }
        maybeReconnect(app, settings, store);
    }

    private static void maybeReconnect(Context app, AutomationSettings settings, NetworkMonitorStateStore store) {
        NetworkMonitorState state = store.get();
        int max = AutomationSettings.clampReconnectAttempts(settings.reconnectMaxAttempts);
        if (state.reconnectPaused || state.reconnectAttemptCount >= max) {
            state.reconnectPaused = true;
            state.lastReconnectError = "Automatic reconnection paused after " + max + " attempts. Open the app or tap Start.";
            store.save(state);
            SystemNotifier.serverFailure(app, state.lastReconnectError);
            return;
        }
        int nextAttempt = state.reconnectAttemptCount + 1;
        state.reconnectAttemptCount = nextAttempt;
        state.lastReconnectAttemptMillis = System.currentTimeMillis();
        state.lastReconnectError = "";
        store.save(state);

        // Use ForegroundStartHelper's bounded dispatch (handles Android 12+ background limits).
        ForegroundStartHelper.StartResult result = ForegroundStartHelper.startServer(app, false);
        NetworkMonitorState after = store.get();
        if (result.accepted) {
            // Actual running state is confirmed by ServerService; record attempt only.
            after.lastReconnectError = "";
            store.save(after);
        } else {
            after.reconnectFailureCount++;
            after.lastReconnectError = SystemLogSanitizer.sanitize(result.error);
            if (nextAttempt >= max) {
                after.reconnectPaused = true;
                after.lastReconnectError = "Automatic reconnection paused after " + max + " attempts: "
                        + SystemLogSanitizer.sanitize(result.error);
                SystemNotifier.serverFailure(app, after.lastReconnectError);
            } else {
                // schedule a bounded retry using the existing deferred-start mechanism
                int delaySeconds = AutomationSettings.clampReconnectDelay(settings.reconnectBaseDelaySeconds);
                long delayMs = computeBackoffDelayMs(delaySeconds, nextAttempt);
                ForegroundStartHelper.scheduleDeferredStartAt(app, nextAttempt, delayMs);
            }
            store.save(after);
        }
    }

    public static long computeBackoffDelayMs(int baseSeconds, int attempt) {
        long baseMs = Math.max(5, baseSeconds) * 1000L;
        long delay = baseMs;
        for (int i = 1; i < attempt && delay < 120_000L; i++) delay = Math.min(120_000L, delay * 2);
        return delay;
    }

    static void recordTypeOnly(Context context, NetworkCapabilities caps) {
        Context app = context.getApplicationContext();
        NetworkMonitorStateStore store = NetworkMonitorStateStore.get(app);
        NetworkMonitorState state = store.get();
        String type = describeCapabilities(caps);
        if (type.equals(state.lastNetworkType)) return;
        state.lastNetworkType = type;
        state.lastChangeMillis = System.currentTimeMillis();
        store.save(state);
    }

    static void recordCurrentSnapshot(Context context, String status) {
        Context app = context.getApplicationContext();
        NetworkMonitorStateStore store = NetworkMonitorStateStore.get(app);
        NetworkMonitorState state = store.get();
        state.lastNetworkType = describeCurrentNetwork(app);
        if (status != null && !"unknown".equals(status)) state.lastNetworkStatus = status;
        else state.lastNetworkStatus = hasAnyNetwork(app) ? "available" : "unavailable";
        state.lastChangeMillis = System.currentTimeMillis();
        store.save(state);
    }

    public static boolean hasAnyNetwork(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
        } catch (Exception e) {
            return false;
        }
    }

    public static String describeCurrentNetwork(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "unknown";
            Network n = cm.getActiveNetwork();
            if (n == null) return "none";
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            return describeCapabilities(caps);
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String describeCapabilities(NetworkCapabilities caps) {
        if (caps == null) return "none";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cellular";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ethernet";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "vpn";
        return "other";
    }

    /** Called by ServerService when it becomes running so paused reconnect state can clear. */
    public static void onServerRunning(Context context) {
        Context app = context.getApplicationContext();
        NetworkMonitorStateStore store = NetworkMonitorStateStore.get(app);
        NetworkMonitorState state = store.get();
        if (state.reconnectAttemptCount == 0 && state.reconnectFailureCount == 0 && !state.reconnectPaused
                && "".equals(state.lastReconnectError)) return;
        state.reconnectAttemptCount = 0;
        state.reconnectFailureCount = 0;
        state.reconnectPaused = false;
        state.lastReconnectError = "";
        state.lastReconnectSuccessMillis = System.currentTimeMillis();
        state.lastNetworkType = describeCurrentNetwork(app);
        state.lastNetworkStatus = hasAnyNetwork(app) ? "available" : state.lastNetworkStatus;
        store.save(state);
    }
}
