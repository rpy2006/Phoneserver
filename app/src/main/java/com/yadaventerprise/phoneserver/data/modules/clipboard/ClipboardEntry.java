package com.yadaventerprise.phoneserver.data.modules.clipboard;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

/** A bounded-lifetime clipboard snapshot encrypted with the Keystore-backed box. */
public final class ClipboardEntry {

    public String id;
    public String encryptedContent = "";
    public String source = ClipboardPolicy.SOURCE_API;
    public long createdAt;
    public long expiresAt;

    public static ClipboardEntry create(String id, String plainText, String source,
                                        int maxChars, int ttlSeconds, long nowMillis) {
        ClipboardEntry entry = new ClipboardEntry();
        entry.id = id == null || id.isEmpty() ? StorageLayout.generateId() : id;
        entry.encryptedContent = ModuleSecretBox.encrypt(
                ClipboardPolicy.normalizeText(plainText, maxChars));
        entry.source = ClipboardPolicy.normalizeSource(source);
        entry.createdAt = nowMillis;
        entry.expiresAt = nowMillis + Math.max(ClipboardConfig.MIN_TTL_SECONDS,
                Math.min(ClipboardConfig.MAX_TTL_SECONDS, ttlSeconds)) * 1000L;
        return entry;
    }

    public String plainContent() {
        return ModuleSecretBox.decrypt(encryptedContent);
    }

    public boolean isExpired(long nowMillis) {
        return expiresAt <= nowMillis;
    }

    public JSONObject toStoredJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("encryptedContent", encryptedContent)
                .put("source", source)
                .put("createdAt", createdAt)
                .put("expiresAt", expiresAt);
    }

    /** API view; callers must respond with Cache-Control: no-store. */
    public JSONObject toPublicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("content", plainContent())
                .put("source", source)
                .put("createdAt", createdAt)
                .put("expiresAt", expiresAt);
    }

    /** Safe for logs and compact listings; never includes clipboard content. */
    public JSONObject toSummaryJson() throws org.json.JSONException {
        return new JSONObject()
                .put("id", id)
                .put("source", source)
                .put("length", plainContent().length())
                .put("createdAt", createdAt)
                .put("expiresAt", expiresAt);
    }

    public static ClipboardEntry fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        String content = json.optString("encryptedContent", "");
        if (!ClipboardPolicy.validId(id) || !ModuleSecretBox.isEncrypted(content)) return null;
        ClipboardEntry entry = new ClipboardEntry();
        entry.id = id;
        entry.encryptedContent = content;
        entry.source = ClipboardPolicy.normalizeSource(json.optString("source", ""));
        entry.createdAt = json.optLong("createdAt", 0L);
        entry.expiresAt = json.optLong("expiresAt", 0L);
        return entry;
    }
}
