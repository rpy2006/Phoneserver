package com.yadaventerprise.phoneserver.data.modules.qr;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

/** A saved QR payload. Content is encrypted at rest to avoid leaking secrets/tokens in plaintext files. */
public final class QrEntry {
    public String id;
    public String name = "";
    public String encryptedContent = "";
    public int size = QrPolicy.DEFAULT_SIZE;
    public int margin = QrPolicy.DEFAULT_MARGIN;
    public long createdAt;
    public long updatedAt;

    public static QrEntry create(String id, String name, String content, int size, int margin, long now) {
        QrEntry e = new QrEntry();
        e.id = id == null || id.isEmpty() ? StorageLayout.generateId() : id;
        e.name = QrPolicy.normalizeName(name);
        e.encryptedContent = ModuleSecretBox.encrypt(QrPolicy.normalizeContent(content));
        e.size = QrPolicy.clampSize(size);
        e.margin = QrPolicy.clampMargin(margin);
        e.createdAt = now;
        e.updatedAt = now;
        return e;
    }

    public String plainContent() { return ModuleSecretBox.decrypt(encryptedContent); }

    public JSONObject toStoredJson() throws org.json.JSONException {
        return new JSONObject().put("id", id).put("name", name).put("encryptedContent", encryptedContent)
                .put("size", size).put("margin", margin).put("createdAt", createdAt).put("updatedAt", updatedAt);
    }

    /** Public metadata includes content only because caller is already authorized; still never logged. */
    public JSONObject toPublicJson() throws org.json.JSONException {
        return new JSONObject().put("id", id).put("name", name).put("content", plainContent())
                .put("size", size).put("margin", margin).put("createdAt", createdAt).put("updatedAt", updatedAt);
    }

    public static QrEntry fromJson(JSONObject json) {
        if (json == null) return null;
        String id = json.optString("id", "");
        String content = json.optString("encryptedContent", "");
        if (!QrPolicy.validId(id) || !ModuleSecretBox.isEncrypted(content)) return null;
        QrEntry e = new QrEntry();
        e.id = id; e.name = QrPolicy.normalizeName(json.optString("name", ""));
        e.encryptedContent = content;
        e.size = QrPolicy.clampSize(json.optInt("size", QrPolicy.DEFAULT_SIZE));
        e.margin = QrPolicy.clampMargin(json.optInt("margin", QrPolicy.DEFAULT_MARGIN));
        e.createdAt = json.optLong("createdAt", 0L); e.updatedAt = json.optLong("updatedAt", 0L);
        return e;
    }
}
