package com.yadaventerprise.phoneserver.data.modules.qr;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.ByteArrayOutputStream;
import java.util.EnumMap;
import java.util.Map;

/** QR generation and catalog operations. No QR payloads are logged. */
public final class QrService {
    private QrService() {}

    public static QrEntry create(Context context, String name, String content, int size, int margin) throws Exception {
        Context app = context.getApplicationContext();
        QrStore store = QrStore.get(app);
        QrConfig config = store.getConfig();
        if (!config.enabled) throw new IllegalStateException("qr manager is disabled");
        String clean = QrPolicy.normalizeContent(content);
        if (clean.isEmpty()) throw new IllegalArgumentException("qr content is required");
        QrEntry entry = QrEntry.create(StorageLayout.generateId(), name, clean, size <= 0 ? config.defaultSize : size, margin, System.currentTimeMillis());
        // Validate renderability before persisting.
        renderPng(entry.plainContent(), entry.size, entry.margin);
        if (!store.save(entry, config.maxItems)) throw new IllegalStateException("qr item limit reached");
        return entry;
    }

    public static QrEntry update(Context context, QrEntry current, String name, String content, Integer size, Integer margin) throws Exception {
        Context app = context.getApplicationContext();
        QrStore store = QrStore.get(app);
        QrConfig config = store.getConfig();
        if (!config.enabled) throw new IllegalStateException("qr manager is disabled");
        QrEntry updated = QrEntry.fromJson(current.toStoredJson());
        if (updated == null) throw new IllegalStateException("qr item unreadable");
        if (name != null) updated.name = QrPolicy.normalizeName(name);
        if (content != null) {
            String clean = QrPolicy.normalizeContent(content);
            if (clean.isEmpty()) throw new IllegalArgumentException("qr content is required");
            updated.encryptedContent = com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox.encrypt(clean);
        }
        if (size != null) updated.size = QrPolicy.clampSize(size.intValue());
        if (margin != null) updated.margin = QrPolicy.clampMargin(margin.intValue());
        updated.updatedAt = System.currentTimeMillis();
        renderPng(updated.plainContent(), updated.size, updated.margin);
        if (!store.save(updated, config.maxItems)) throw new IllegalStateException("qr item limit reached");
        return updated;
    }

    public static byte[] renderPng(String content, int size, int margin) throws Exception {
        String clean = QrPolicy.normalizeContent(content);
        if (clean.isEmpty()) throw new IllegalArgumentException("qr content is required");
        int finalSize = QrPolicy.clampSize(size);
        int finalMargin = QrPolicy.clampMargin(margin);
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, Integer.valueOf(finalMargin));
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        BitMatrix matrix = new QRCodeWriter().encode(clean, BarcodeFormat.QR_CODE, finalSize, finalSize, hints);
        Bitmap bitmap = Bitmap.createBitmap(finalSize, finalSize, Bitmap.Config.ARGB_8888);
        for (int x = 0; x < finalSize; x++) {
            for (int y = 0; y < finalSize; y++) {
                bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
            bitmap.recycle();
            throw new IllegalStateException("qr encoding failed");
        }
        bitmap.recycle();
        return out.toByteArray();
    }
}
