package com.yadaventerprise.phoneserver.data.remote;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;

/**
 * Final authorization check for a remote bearer session.
 *
 * <p>A valid token is not enough: the underlying user or device must still
 * exist and be trusted. A revoked or disconnected identity invalidates all of
 * its sessions immediately, not just the session named in the request.
 */
public final class RemoteSessionGuard {

    private RemoteSessionGuard() {
    }

    public static RemoteSession verify(Context context, String token, long idleTimeoutMillis) {
        RemoteSession session = RemoteSessionStore.get(context).verify(token, idleTimeoutMillis);
        if (session == null) return null;
        if (RemoteSession.SUBJECT_USER.equals(session.subjectType)) {
            RemoteUser user = RemoteUserStore.get(context).get(session.subjectId);
            if (user == null || !user.isActive()) {
                revokeAndRecord(context, session, "user is no longer active");
                return null;
            }
            return session;
        }
        if (RemoteSession.SUBJECT_DEVICE.equals(session.subjectType)) {
            RemoteDevice device = RemoteDeviceStore.get(context).get(session.subjectId);
            if (device == null || device.revoked || device.disconnected) {
                revokeAndRecord(context, session, "device is no longer trusted");
                return null;
            }
            return session;
        }
        revokeAndRecord(context, session, "unknown session subject");
        return null;
    }

    private static void revokeAndRecord(Context context, RemoteSession session, String reason) {
        RemoteSessionStore.get(context).revokeSubject(session.subjectType, session.subjectId);
        try {
            SecurityEvent event = new SecurityEvent();
            event.time = System.currentTimeMillis();
            event.type = SecurityEvent.TYPE_SESSION_REJECTED;
            event.severity = SecurityEvent.SEVERITY_MEDIUM;
            event.ip = session.ip == null ? "" : session.ip;
            event.detail = reason + "; all sessions for this identity revoked";
            SecurityEventStore.get(context).append(event);
        } catch (Exception ignored) {
            // Auditing must not turn a rejection into a server error.
        }
    }
}
