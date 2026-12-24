package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.util.NetworkUtils;

/** Single source of real server status for the Quick Settings tile, widgets, and screens. */
public final class ServerStatusProvider {

    public static final int MAX_DETAIL_LENGTH = 96;

    public static final class Snapshot {
        public final String status;
        public final String title;
        public final String detail;
        public final int iconRes;
        public final boolean active;
        public final boolean stopAction;

        private Snapshot(String status, String title, String detail, int iconRes,
                         boolean active, boolean stopAction) {
            this.status = status;
            this.title = title;
            this.detail = detail;
            this.iconRes = iconRes;
            this.active = active;
            this.stopAction = stopAction;
        }
    }

    private ServerStatusProvider() {
    }

    public static Snapshot snapshot(Context context) {
        if (context == null) {
            return new Snapshot(ForegroundServiceState.STATUS_STOPPED, "PhoneServer off",
                    "Status unavailable", android.R.drawable.presence_offline, false, false);
        }
        if (ServerService.isServerRunning()) {
            return new Snapshot(ForegroundServiceState.STATUS_RUNNING, "PhoneServer on",
                    runningSummary(context), android.R.drawable.presence_online, true, true);
        }
        ForegroundServiceState state = ForegroundServiceStateStore.get(context).get();
        if (ForegroundServiceState.STATUS_FAILED.equals(state.status)) {
            String detail = SystemLogSanitizer.sanitize(state.lastStartError);
            if (detail.isEmpty()) detail = "The server could not bind to its port.";
            return new Snapshot(ForegroundServiceState.STATUS_FAILED, "Needs attention",
                    truncate(detail), android.R.drawable.presence_away, false, false);
        }
        if (ForegroundServiceState.STATUS_STARTING.equals(state.status)) {
            return new Snapshot(ForegroundServiceState.STATUS_STARTING, "PhoneServer starting",
                    "Preparing listener on port " + ServerService.PORT,
                    android.R.drawable.presence_away, false, true);
        }
        return new Snapshot(ForegroundServiceState.STATUS_STOPPED, "PhoneServer off",
                "Tap to start", android.R.drawable.presence_offline, false, false);
    }

    public static String truncate(String value) {
        String safe = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
        return safe.length() <= MAX_DETAIL_LENGTH
                ? safe : safe.substring(0, MAX_DETAIL_LENGTH - 1) + '\u2026';
    }

    private static String runningSummary(Context context) {
        String ip = NetworkUtils.getLocalIpAddress();
        String summary = ip != null ? "Running at " + ip + ":" + ServerService.PORT
                : "Running on port " + ServerService.PORT;
        HttpsConfig https = HttpsConfigStore.get(context).get();
        if (https.enabled) {
            summary += ServerService.isHttpsRunning()
                    ? " · HTTPS " + https.port
                    : " · HTTPS starting on " + https.port;
        }
        return truncate(summary);
    }
}
