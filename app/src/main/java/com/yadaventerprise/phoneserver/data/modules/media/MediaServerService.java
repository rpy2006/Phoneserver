package com.yadaventerprise.phoneserver.data.modules.media;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import org.json.JSONObject;

/** Signed short-lived stream tickets and play logging for the Media Server. */
public final class MediaServerService {

    private static final long MAX_TICKET_LIFETIME_MS = 15L * 60L * 1000L;

    private MediaServerService() {
    }

    /** Issues a signed, short-lived URL for browser-native range streaming. */
    public static JSONObject createTicket(Context context, String fileId, long now) throws Exception {
        Context app = context.getApplicationContext();
        MediaServerStore store = MediaServerStore.get(app);
        MediaServerConfig config = store.getConfig();
        if (!config.enabled) throw new IllegalStateException("media server is disabled");
        MediaIndexEntry entry = store.find(fileId);
        if (entry == null) throw new IllegalArgumentException("media item not found");
        long expiresAt = now + config.ticketTtlSeconds * 1000L;
        String payload = expiresAt + "." + entry.fileId + "." + entry.projectId;
        String signature = WebhookDispatcher.signHmac(payload, config.signingSecret);
        JSONObject result = MediaServerPolicy.streamUrl(entry.fileId, expiresAt, signature);
        result.put("fileId", entry.fileId);
        return result;
    }

    /** Verifies signature, lifetime and index membership before streaming. */
    public static MediaIndexEntry verifyTicket(Context context, String fileId,
                                               String expiresAtRaw, String signature, long now) {
        if (context == null || fileId == null || expiresAtRaw == null || signature == null) return null;
        long expiresAt;
        try {
            expiresAt = Long.parseLong(expiresAtRaw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (expiresAt <= now || expiresAt > now + MAX_TICKET_LIFETIME_MS) return null;
        MediaServerStore store = MediaServerStore.get(context.getApplicationContext());
        MediaServerConfig config = store.getConfig();
        if (!config.enabled) return null;
        MediaIndexEntry entry = store.find(fileId);
        if (entry == null) return null;
        boolean valid = WebhookDispatcher.verifySignature(config.signingSecret,
                String.valueOf(expiresAt), entry.fileId, entry.projectId, signature);
        return valid ? entry : null;
    }

    public static void recordPlay(Context context, MediaIndexEntry entry, int status, boolean range) {
        try {
            MediaServerStore store = MediaServerStore.get(context.getApplicationContext());
            store.append(MediaPlayEntry.create(System.currentTimeMillis(), entry, status, range),
                    store.getConfig().maxHistory);
        } catch (Exception ignored) {
        }
    }
}
