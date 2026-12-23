package com.yadaventerprise.phoneserver.data.modules.clipboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Posts, captures, expires and applies clipboard snapshots without leaking content to logs. */
public final class ClipboardSyncService {

    public static final String EVENT_CLIPBOARD = "clipboard.changed";
    private static final long MAIN_THREAD_TIMEOUT_MS = 3000L;

    private ClipboardSyncService() {
    }

    public static ClipboardEntry post(Context context, String text, String source, long nowMillis)
            throws Exception {
        Context app = context.getApplicationContext();
        ClipboardStore store = ClipboardStore.get(app);
        ClipboardConfig config = store.getConfig();
        if (!config.enabled || !config.allowWrite) {
            throw new IllegalStateException("clipboard writes are disabled");
        }
        String clean = ClipboardPolicy.normalizeText(text, config.maxChars);
        if (clean.isEmpty()) throw new IllegalArgumentException("clipboard text is empty");
        List<ClipboardEntry> existing = store.entries(nowMillis);
        if (!existing.isEmpty() && clean.equals(existing.get(0).plainContent())) {
            return existing.get(0);
        }
        ClipboardEntry entry = ClipboardEntry.create(StorageLayout.generateId(), clean,
                source, config.maxChars, config.ttlSeconds, nowMillis);
        if (!store.save(entry, config.historySize, nowMillis)) {
            throw new IllegalStateException("could not save clipboard entry");
        }
        notifyChange(app);
        return entry;
    }

    /** Safe to call from either the UI thread or a server thread. */
    public static ClipboardEntry captureFromDevice(Context context, long nowMillis) throws Exception {
        Context app = context.getApplicationContext();
        final String[] captured = new String[1];
        final Exception[] failure = new Exception[1];
        runOnMainThread(() -> {
            try {
                ClipboardManager manager = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = manager == null ? null : manager.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(app);
                    captured[0] = text == null ? "" : text.toString();
                }
            } catch (Exception e) {
                failure[0] = e;
            }
        });
        if (failure[0] != null) throw new IllegalStateException("clipboard capture failed", failure[0]);
        return post(app, captured[0] == null ? "" : captured[0], ClipboardPolicy.SOURCE_DEVICE, nowMillis);
    }

    /** Safe to call from either the UI thread or a server thread. */
    public static boolean applyToDevice(Context context, ClipboardEntry entry) throws Exception {
        Context app = context.getApplicationContext();
        ClipboardConfig config = ClipboardStore.get(app).getConfig();
        if (!config.enabled || !config.allowRead) {
            throw new IllegalStateException("clipboard read/apply is disabled");
        }
        final String plain = entry.plainContent();
        final Exception[] failure = new Exception[1];
        runOnMainThread(() -> {
            try {
                ClipboardManager manager = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                if (manager != null) manager.setPrimaryClip(ClipData.newPlainText("PhoneServer", plain));
            } catch (Exception e) {
                failure[0] = e;
            }
        });
        if (failure[0] != null) throw new IllegalStateException("clipboard apply failed", failure[0]);
        notifyChange(app);
        return true;
    }

    public static JSONArray summaries(Context context, int limit, long nowMillis) throws Exception {
        List<ClipboardEntry> entries = ClipboardStore.get(context.getApplicationContext())
                .entries(nowMillis);
        JSONArray out = new JSONArray();
        int cap = Math.max(1, Math.min(limit, ClipboardConfig.MAX_HISTORY));
        for (int i = 0; i < entries.size() && i < cap; i++) {
            out.put(entries.get(i).toSummaryJson());
        }
        return out;
    }

    private static void runOnMainThread(Runnable action) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                action.run();
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(MAIN_THREAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("clipboard main-thread operation timed out");
        }
    }

    private static void notifyChange(Context app) {
        NotificationHub.publish(app, EVENT_CLIPBOARD, "Clipboard Sync",
                "Clipboard entry updated", "info");
    }
}
