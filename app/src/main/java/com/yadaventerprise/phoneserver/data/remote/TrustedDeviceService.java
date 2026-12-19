package com.yadaventerprise.phoneserver.data.remote;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import java.util.UUID;
import org.json.JSONObject;

/**
 * One place for the two trust transitions that matter: approving a pairing
 * request (which creates a trusted device) and revoking a device (which ends
 * every session that identity holds).
 *
 * <p>The local Security Center UI and the remote HTTP API both use these
 * methods so the two paths cannot drift apart. Every transition writes a real
 * security event derived from the change that was actually made.
 */
public final class TrustedDeviceService {

    private TrustedDeviceService() {
    }

    /**
     * Approves a pending pairing request and registers the device it named.
     * Registration is rolled back if the request can no longer be approved,
     * so a rejected/consumed request can never leave a trusted device behind.
     *
     * @return the approved request, or {@code null} when it is no longer active
     */
    public static RemotePairingRequest approvePairing(Context context, String requestId,
                                                       String approver) {
        if (requestId == null || requestId.isEmpty()) return null;
        RemotePairingStore pairings = RemotePairingStore.get(context);
        RemotePairingRequest pending = pairings.get(requestId);
        if (pending == null
                || !RemotePairingRequest.STATUS_PENDING.equals(pending.status)) return null;

        String deviceId = UUID.randomUUID().toString();
        RemoteDevice draft = new RemoteDevice();
        draft.name = pending.deviceName.isEmpty() ? pending.requestedName : pending.deviceName;
        if (!pending.deviceInfo.isEmpty()) {
            try {
                draft.applyHeartbeat(new JSONObject(pending.deviceInfo));
            } catch (Exception ignored) {
                // Device info is untrusted client input; a bad payload only
                // costs us the optional hardware details.
            }
        }
        RemoteDevice registered = RemoteDeviceStore.get(context).register(deviceId, draft);
        RemotePairingRequest approved = pairings.approve(requestId, approver, deviceId);
        if (approved == null) {
            // Another approver may have consumed the request between our check
            // and the approve call. Never leave an unbound trusted device.
            if (registered != null) RemoteDeviceStore.get(context).remove(registered.id);
            return null;
        }
        record(context, SecurityEvent.TYPE_DEVICE_APPROVED, SecurityEvent.SEVERITY_LOW,
                "device " + deviceId + " approved by " + safe(approver));
        return approved;
    }

    /**
     * Revokes a trusted device and every session issued to that device. The
     * device's current session id is captured before revocation clears it.
     *
     * @return the revoked device, or {@code null} when the id was unknown
     */
    public static RemoteDevice revokeDevice(Context context, String deviceId, String detail) {
        if (deviceId == null || deviceId.isEmpty()) return null;
        RemoteDeviceStore store = RemoteDeviceStore.get(context);
        RemoteDevice existing = store.get(deviceId);
        String sessionId = existing == null ? "" : existing.sessionId;
        RemoteDevice device = store.revoke(deviceId);
        if (device == null) return null;

        RemoteSessionStore sessions = RemoteSessionStore.get(context);
        if (!sessionId.isEmpty()) sessions.revoke(sessionId);
        int revoked = sessions.revokeSubjectCount(RemoteSession.SUBJECT_DEVICE, deviceId);
        record(context, SecurityEvent.TYPE_DEVICE_REVOKED, SecurityEvent.SEVERITY_MEDIUM,
                "device " + deviceId + " revoked; " + revoked + " session(s) ended"
                        + (detail == null || detail.isEmpty() ? "" : "; " + safe(detail)));
        return device;
    }

    private static void record(Context context, String type, String severity, String detail) {
        SecurityEvent event = new SecurityEvent();
        event.time = System.currentTimeMillis();
        event.type = type;
        event.severity = severity;
        event.path = "trusted-device";
        event.detail = detail;
        SecurityEventStore.get(context).append(event);
    }

    private static String safe(String value) {
        if (value == null) return "unknown";
        return value.length() > 80 ? value.substring(0, 80) : value;
    }
}
