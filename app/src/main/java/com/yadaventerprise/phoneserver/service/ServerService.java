package com.yadaventerprise.phoneserver.service;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import com.yadaventerprise.phoneserver.ads.AdNetworkManager;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.network.tls.TlsCertificateStore;
import com.yadaventerprise.phoneserver.network.tls.TlsContextFactory;
import com.yadaventerprise.phoneserver.network.tls.TlsIdentity;
import com.yadaventerprise.phoneserver.util.IconSwitcher;
import java.io.File;
import javax.net.ssl.SSLContext;
import org.json.JSONObject;

public class ServerService extends Service {

    public static final String CHANNEL_ID = ServerForegroundNotification.CHANNEL_ID;
    public static final int NOTIFICATION_ID = ServerForegroundNotification.NOTIFICATION_ID;
    public static final int PORT = 8080;

    public static final String ACTION_START = "com.yadaventerprise.phoneserver.START";
    public static final String ACTION_STOP = "com.yadaventerprise.phoneserver.STOP";
    public static final String ACTION_RESTART = "com.yadaventerprise.phoneserver.RESTART";

    private static final long NOTIFICATION_REFRESH_INTERVAL_MS = 30_000L;

    private static SimpleHttpServer server;
    private static SimpleHttpServer secureServer;
    private static long startTimeMillis = 0;
    private HandlerThread refreshThread;
    private Handler refreshHandler;
    private final Runnable refreshNotificationRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                if (isServerRunning()) {
                    ServerForegroundNotification.update(ServerService.this,
                            ServerForegroundNotification.Status.RUNNING, "");
                }
            } finally {
                if (refreshHandler != null) {
                    refreshHandler.postDelayed(this, NOTIFICATION_REFRESH_INTERVAL_MS);
                }
            }
        }
    };
    private final Runnable wakeLockRenewRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                if (!WakeLockManager.applyPolicy(ServerService.this)) {
                    return; // disabled or unavailable; do not keep rescheduling
                }
            } finally {
                if (refreshHandler != null && WakeLockManager.isHeld()) {
                    refreshHandler.postDelayed(this, WakeLockManager.computeRenewIntervalMs(
                            AutomationSettingsStore.get(ServerService.this).get().wakeLockTimeoutMinutes));
                }
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        ServerForegroundNotification.createChannel(this);
        refreshThread = new HandlerThread("PhoneServer-NotificationStatus");
        refreshThread.start();
        refreshHandler = new Handler(refreshThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            ContentStore.setServerDesiredRunning(this, false);
            ForegroundStartHelper.cancelDeferredStart(this);
            ForegroundServiceStateStore stateStore = ForegroundServiceStateStore.get(this);
            ForegroundServiceState state = stateStore.get();
            state.status = ForegroundServiceState.STATUS_STOPPED;
            state.lastStopMillis = System.currentTimeMillis();
            state.consecutiveStartFailures = 0;
            state.lastStartError = "";
            stateStore.save(state);
            if (refreshHandler != null) refreshHandler.removeCallbacks(wakeLockRenewRunnable);
            WakeLockManager.release(this);
            ServerForegroundNotification.stopForeground(this);
            refreshExternalControls();
            stopServer(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        boolean userInitiated = intent != null
                && intent.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, false);
        if (!ServerForegroundNotification.startForeground(this,
                ServerForegroundNotification.Status.STARTING, "")) {
            reportStartFailure("Android refused the foreground service type or notification: "
                    + ForegroundServiceStateStore.get(this).get().lastStartError);
            WakeLockManager.release(this);
            stopServer(false);
            ServerForegroundNotification.stopForeground(this);
            refreshExternalControls();
            stopSelf();
            return START_NOT_STICKY;
        }
        refreshHandler.removeCallbacks(refreshNotificationRunnable);
        refreshHandler.removeCallbacks(wakeLockRenewRunnable);
        refreshHandler.postDelayed(refreshNotificationRunnable, NOTIFICATION_REFRESH_INTERVAL_MS);
        scheduleWakeLockPolicy();
        if (ACTION_RESTART.equals(action)) {
            String restartId = intent.getStringExtra(ServerRestartManager.EXTRA_RESTART_ID);
            String actor = intent.getStringExtra(ServerRestartManager.EXTRA_RESTART_ACTOR);
            String source = intent.getStringExtra(ServerRestartManager.EXTRA_RESTART_SOURCE);
            ServerRestartManager.executeAsync(this, restartId, actor, source,
                    () -> stopServerForRestart(),
                    () -> startServer(false));
            return START_STICKY;
        }
        startServer(userInitiated);
        return START_STICKY;
    }

    private void startServer(boolean userInitiated) {
        ForegroundServiceStateStore stateStore = ForegroundServiceStateStore.get(this);
        ForegroundServiceState state = stateStore.get();
        if (!userInitiated && ForegroundStartHelper.shouldThrottleAutomaticStart(this)) {
            String message = "Too many recent start failures; automatic retry paused for "
                    + (ForegroundStartHelper.START_FAILURE_COOLDOWN_MS / 1000L) + "s";
            state.status = ForegroundServiceState.STATUS_FAILED;
            state.lastStartError = message;
            stateStore.save(state);
            ServerForegroundNotification.update(this, ServerForegroundNotification.Status.FAILED, message);
            return;
        }
        ContentStore.setServerDesiredRunning(this, true);
        state.status = ForegroundServiceState.STATUS_STARTING;
        state.lastStartAttemptMillis = System.currentTimeMillis();
        stateStore.save(state);
        com.yadaventerprise.phoneserver.data.network.BandwidthLimiter.get().refresh(this);
        try {
            com.yadaventerprise.phoneserver.data.transfer.TransferManager tm = com.yadaventerprise.phoneserver.data.transfer.TransferManager.get(this);
            tm.recoverInterrupted();
            tm.resumeInterrupted();
        } catch (Exception ignored) {}
        try {
            com.yadaventerprise.phoneserver.data.hosting.DeploymentRecoveryManager.get(this).recover();
        } catch (Exception ignored) {}
        if (server == null) server = new SimpleHttpServer(this, PORT);
        boolean started = false;
        String error = "";
        if (!server.isRunning()) {
            started = server.start();
            error = server.getLastStartError();
            if (started) {
                state.status = ForegroundServiceState.STATUS_RUNNING;
                state.lastSuccessfulStartMillis = System.currentTimeMillis();
                state.consecutiveStartFailures = 0;
                state.lastStartError = "";
                stateStore.save(state);
                startTimeMillis = System.currentTimeMillis();
                ServerStats.get().reset();
                com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor.resetServerBaseline();
                com.yadaventerprise.phoneserver.network.http.ConnectionMonitor.reset();
                ServerStats.get().logServerStarted();
                try {
                    com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore lbStore =
                            com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore.get(this);
                    com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig lbConfig =
                            lbStore.config();
                    if (lbConfig.nodeId.isEmpty()) {
                        lbConfig.nodeId = "phone-"
                                + com.yadaventerprise.phoneserver.data.storage.StorageLayout.generateId();
                        lbStore.saveConfig(lbConfig);
                    }
                    com.yadaventerprise.phoneserver.network.http.LoadBalancerGateway.get()
                            .syncConfig(lbStore);
                } catch (Exception ignored) {
                }
                IconSwitcher.setOnline(this, true);
                JSONObject data = new JSONObject();
                try {
                    data.put("port", PORT);
                    data.put("https", HttpsConfigStore.get(this).get().enabled);
                } catch (Exception ignored) {
                }
                WebhookDispatcher.emit(this, WebhookDispatcher.EVENT_SERVER_STARTED, data);
            }
        } else {
            started = true;
            state.status = ForegroundServiceState.STATUS_RUNNING;
            state.lastSuccessfulStartMillis = System.currentTimeMillis();
            state.consecutiveStartFailures = 0;
            state.lastStartError = "";
            stateStore.save(state);
        }
        boolean httpsStarted = startHttpsIfEnabled();
        if (!started && !httpsStarted) {
            String reason = error.isEmpty() ? "The server could not bind to its port." : error;
            state = stateStore.get();
            state.status = ForegroundServiceState.STATUS_FAILED;
            state.consecutiveStartFailures++;
            state.lastStartError = SystemLogSanitizer.sanitize(reason);
            state.lastStartErrorMillis = System.currentTimeMillis();
            stateStore.save(state);
            reportStartFailure(reason);
            ServerForegroundNotification.update(this, ServerForegroundNotification.Status.FAILED, reason);
            refreshExternalControls();
            if (!ForegroundStartHelper.shouldThrottleAutomaticStart(this)) {
                ForegroundStartHelper.scheduleDeferredStart(this,
                        Math.min(state.consecutiveStartFailures, ForegroundStartHelper.MAX_DEFERRED_ATTEMPTS));
            }
        } else if (started) {
            ServerForegroundNotification.update(this, ServerForegroundNotification.Status.RUNNING, "");
            NetworkMonitor.onServerRunning(this);
            reportRecoveryIfNeeded();
            warnIfStorageLow();
            refreshExternalControls();
        }
        AdNetworkManager.startIfEnabled(this);
        com.yadaventerprise.phoneserver.data.network.ddns.DdnsScheduler.scheduleNext(this);
        BackupScheduler.scheduleNext(this);
        ScheduledTaskScheduler.scheduleNext(this);
        MaintenanceScheduler.scheduleNext(this);
        ServerWatchdog.scheduleNext(this);
        NetworkMonitor.start(this);
    }

    private void refreshExternalControls() {
        ServerTileService.requestRefresh(this);
        ServerStatusWidgetProvider.updateAll(this);
    }

    private boolean startHttpsIfEnabled() {
        HttpsConfig config = HttpsConfigStore.get(this).get();
        if (!config.enabled) {
            if (secureServer != null) {
                secureServer.stop();
                secureServer = null;
            }
            return false;
        }
        if (secureServer != null && secureServer.isRunning()) return true;
        try {
            TlsIdentity identity = TlsCertificateStore.get(this).getOrCreate(this, config);
            SSLContext sslContext = TlsContextFactory.create(identity);
            SimpleHttpServer candidate = new SimpleHttpServer(this, config.port, sslContext);
            if (!candidate.start()) {
                throw new IllegalStateException(candidate.getLastStartError());
            }
            secureServer = candidate;
            return true;
        } catch (Exception e) {
            android.util.Log.e("ServerService", "could not start HTTPS server", e);
            secureServer = null;
            return false;
        }
    }

    private void reportStartFailure(String error) {
        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        if (!settings.serverFailureActive) {
            settings.serverFailureActive = true;
            AutomationSettingsStore.get(this).save(settings);
        }
        SystemEventStore.get(this).error("server", "Server failed to start: " + error);
        JSONObject data = new JSONObject();
        try {
            data.put("error", error);
            data.put("port", PORT);
        } catch (Exception ignored) {
        }
        WebhookDispatcher.emit(this, WebhookDispatcher.EVENT_SERVER_FAILURE, data);
        SystemNotifier.serverFailure(this, error);
    }

    private void reportRecoveryIfNeeded() {
        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        if (!settings.serverFailureActive) return;
        settings.serverFailureActive = false;
        AutomationSettingsStore.get(this).save(settings);
        SystemEventStore.get(this).info("server", "Server recovered and is listening again");
        WebhookDispatcher.emit(this, WebhookDispatcher.EVENT_SERVER_RECOVERED, new JSONObject());
        SystemNotifier.serverRecovered(this);
    }

    private void warnIfStorageLow() {
        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        if (!settings.notifyStorageWarnings) return;
        File root = ContentStore.getDataRoot(this);
        long threshold = Math.max(10, settings.storageWarningMb) * 1024L * 1024L;
        long free = root.getUsableSpace();
        if (free <= 0 || free > threshold) return;
        SystemEventStore.get(this).warn("storage", "Low storage: " + ServerStats.formatBytes(free) + " free");
        JSONObject data = new JSONObject();
        try {
            data.put("freeBytes", free);
        } catch (Exception ignored) {
        }
        WebhookDispatcher.emit(this, WebhookDispatcher.EVENT_STORAGE_WARNING, data);
        SystemNotifier.storageWarning(this, free);
    }

    private void stopServerForRestart() {
        stopServerInternal(false, ServerRestartManager.GRACEFUL_STOP_WAIT_MS);
    }

    private void stopServer(boolean userInitiated) {
        stopServerInternal(userInitiated, userInitiated ? 1500L : 0L);
    }

    private synchronized void stopServerInternal(boolean userInitiated, long gracefulWaitMs) {
        boolean wasRunning = isServerRunning();
        try {
            com.yadaventerprise.phoneserver.data.hosting.DeploymentRecoveryManager.get(this)
                    .manager().processes().stopAll();
        } catch (Exception ignored) {}
        AdNetworkManager.stop(this);
        try {
            com.yadaventerprise.phoneserver.network.http.LoadBalancerGateway.get().stop();
        } catch (Exception ignored) {
        }
        if (server != null) server.stopGracefully(gracefulWaitMs);
        if (secureServer != null) {
            secureServer.stopGracefully(gracefulWaitMs);
            secureServer = null;
        }
        startTimeMillis = 0;
        if (userInitiated) {
            if (refreshHandler != null) refreshHandler.removeCallbacks(wakeLockRenewRunnable);
            WakeLockManager.release(this);
        }
        IconSwitcher.setOnline(this, false);
        if (userInitiated) {
            ServerWatchdog.cancel(this);
            WatchdogRecovery.cancel(this);
            NetworkMonitor.stop(this);
        }
        if (wasRunning) {
            SystemEventStore.get(this).info("server", userInitiated
                    ? "Server stopped by user" : "Server stopped for restart");
            JSONObject data = new JSONObject();
            try {
                data.put("userInitiated", userInitiated);
            } catch (Exception ignored) {
            }
            WebhookDispatcher.emit(this, WebhookDispatcher.EVENT_SERVER_STOPPED, data);
        }
    }

    public static boolean isServerRunning() {
        return (server != null && server.isRunning()) || (secureServer != null && secureServer.isRunning());
    }

    public static boolean isHttpsRunning() {
        return secureServer != null && secureServer.isRunning();
    }

    /** Number of client handler slots currently in use across both listeners. */
    public static int getActiveHandlerCount() {
        int count = 0;
        if (server != null) count += server.getActiveClientCount();
        if (secureServer != null) count += secureServer.getActiveClientCount();
        return count;
    }

    /** Milliseconds the server has been running, or 0 if it's not running. */
    public static long getUptimeMillis() {
        if (!isServerRunning() || startTimeMillis == 0) return 0;
        return System.currentTimeMillis() - startTimeMillis;
    }

    private void scheduleWakeLockPolicy() {
        boolean held = WakeLockManager.applyPolicy(this);
        if (held && refreshHandler != null) {
            refreshHandler.removeCallbacks(wakeLockRenewRunnable);
            refreshHandler.postDelayed(wakeLockRenewRunnable, WakeLockManager.computeRenewIntervalMs(
                    AutomationSettingsStore.get(this).get().wakeLockTimeoutMinutes));
        }
    }

    @Override
    public void onDestroy() {
        if (refreshHandler != null) {
            refreshHandler.removeCallbacks(refreshNotificationRunnable);
            refreshHandler.removeCallbacks(wakeLockRenewRunnable);
        }
        stopServer(false);
        WakeLockManager.release(this);
        NetworkMonitor.stop(this);
        ForegroundStartHelper.cancelDeferredStart(this);
        ServerForegroundNotification.stopForeground(this);
        ForegroundServiceStateStore stateStore = ForegroundServiceStateStore.get(this);
        ForegroundServiceState state = stateStore.get();
        if (!ForegroundServiceState.STATUS_FAILED.equals(state.status)) {
            state.status = ForegroundServiceState.STATUS_STOPPED;
            stateStore.save(state);
        }
        if (refreshThread != null) {
            refreshThread.quitSafely();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
