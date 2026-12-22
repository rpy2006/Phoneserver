package com.yadaventerprise.phoneserver.data.modules.status;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubStore;
import com.yadaventerprise.phoneserver.data.modules.photo.PhotoBackupStore;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.reliability.ReliabilityStatus;
import com.yadaventerprise.phoneserver.data.system.DiagnosticsCenter;
import java.util.List;

/** Collects the aggregate snapshot shown on the status page. */
public final class StatusPageCollector {

    public static final String STATUS_OPERATIONAL = "operational";
    public static final String STATUS_DEGRADED = "degraded";
    public static final String STATUS_OUTAGE = "outage";

    private StatusPageCollector() {
    }

    public static String normalizeStatus(String value) {
        if (STATUS_DEGRADED.equalsIgnoreCase(value)) return STATUS_DEGRADED;
        if (STATUS_OUTAGE.equalsIgnoreCase(value)) return STATUS_OUTAGE;
        return STATUS_OPERATIONAL;
    }

    /** Deterministic status resolution shared by collector, renderer and tests. */
    public static String resolveStatus(String reliabilityStatus, int openIncidents) {
        if ("offline".equalsIgnoreCase(reliabilityStatus)) return STATUS_OUTAGE;
        if ("critical".equalsIgnoreCase(reliabilityStatus)) return STATUS_OUTAGE;
        if (openIncidents > 0 || "degraded".equalsIgnoreCase(reliabilityStatus)) return STATUS_DEGRADED;
        return STATUS_OPERATIONAL;
    }

    public static StatusSnapshot collect(Context context) {
        Context app = context.getApplicationContext();
        ReliabilityStatus reliability = DiagnosticsCenter.collectStatus(app);
        StatusPageStore store = StatusPageStore.get(app);
        List<StatusIncident> incidents = store.incidents(StatusPageConfig.MAX_INCIDENTS);
        int open = 0;
        for (StatusIncident incident : incidents) if (incident.isOpen()) open++;

        StatusSnapshot snapshot = new StatusSnapshot();
        snapshot.generatedAt = reliability.generatedAt;
        snapshot.reliabilityStatus = reliability.status;
        snapshot.status = resolveStatus(reliability.status, open);
        snapshot.healthScore = reliability.healthScore;
        snapshot.serverRunning = reliability.serverRunning;
        snapshot.httpsRunning = reliability.httpsRunning;
        snapshot.uptimeMillis = Math.max(0, reliability.uptimeMillis);
        snapshot.requestCount = reliability.requestCount;
        snapshot.errorCount = reliability.errorCount;
        snapshot.blockedCount = reliability.blockedCount;
        snapshot.averageLatencyMillis = reliability.averageLatencyMillis;
        snapshot.ramUsedPercent = reliability.ramUsedPercent;
        snapshot.storageUsedPercent = reliability.storageUsedPercent;
        snapshot.storageFreePercent = reliability.storageFreePercent;
        snapshot.openIncidents = open;
        for (String warning : reliability.warnings) {
            if (snapshot.warnings.size() >= 10) break;
            snapshot.warnings.add(DiagnosticRedactor.sanitize(warning));
        }

        snapshot.services.add(new StatusSnapshot.ServiceCheck("Web server",
                reliability.serverRunning ? STATUS_OPERATIONAL : STATUS_OUTAGE));
        snapshot.services.add(new StatusSnapshot.ServiceCheck("HTTPS",
                reliability.httpsRunning ? STATUS_OPERATIONAL : "not configured"));
        try {
            NotificationHubConfig hub = NotificationHubStore.get(app).getConfig();
            snapshot.services.add(new StatusSnapshot.ServiceCheck("Notification Hub",
                    hub.enabled ? STATUS_OPERATIONAL : "disabled"));
        } catch (Exception ignored) {
            snapshot.services.add(new StatusSnapshot.ServiceCheck("Notification Hub", STATUS_OPERATIONAL));
        }
        snapshot.services.add(new StatusSnapshot.ServiceCheck("Download Manager", STATUS_OPERATIONAL));
        try {
            PhotoBackupStore.PhotoBackupConfig photo = PhotoBackupStore.get(app).getConfig();
            snapshot.services.add(new StatusSnapshot.ServiceCheck("Photo Backup",
                    !photo.enabled ? "disabled"
                            : (photo.lastStatus != null && photo.lastStatus.startsWith("error")
                                    ? STATUS_DEGRADED : STATUS_OPERATIONAL)));
        } catch (Exception ignored) {
            snapshot.services.add(new StatusSnapshot.ServiceCheck("Photo Backup", "disabled"));
        }
        return snapshot;
    }
}
