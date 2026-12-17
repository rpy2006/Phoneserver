package com.yadaventerprise.phoneserver.data.network;

import android.content.Context;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Process-local limiter for PhoneServer transfer streams only. It throttles bytes
 * read/written by this server's HTTP handlers; it does not affect other apps.
 */
public final class BandwidthLimiter {
    private static final BandwidthLimiter INSTANCE = new BandwidthLimiter();

    private final Object lock = new Object();
    private long downWindowStart;
    private long downBytes;
    private long upWindowStart;
    private long upBytes;

    private volatile boolean enabled;
    private volatile long downLimitBps;
    private volatile long upLimitBps;

    // Actual measured bytes (all transfers, regardless of limit) for UI/API.
    private final AtomicLong totalDownBytes = new AtomicLong();
    private final AtomicLong totalUpBytes = new AtomicLong();
    private final AtomicLong sampleWindowStart = new AtomicLong(System.currentTimeMillis());
    private final AtomicLong sampleDownBytes = new AtomicLong();
    private final AtomicLong sampleUpBytes = new AtomicLong();

    private BandwidthLimiter() {
    }

    public static BandwidthLimiter get() {
        return INSTANCE;
    }

    public void configure(BandwidthSettings settings) {
        BandwidthSettings s = settings == null ? new BandwidthSettings() : settings;
        enabled = s.enabled;
        downLimitBps = s.downloadBytesPerSecond();
        upLimitBps = s.uploadBytesPerSecond();
    }

    public void refresh(Context context) {
        if (context == null) return;
        configure(BandwidthSettingsStore.get(context.getApplicationContext()).get());
    }

    public void resetStats() {
        totalDownBytes.set(0);
        totalUpBytes.set(0);
        sampleWindowStart.set(System.currentTimeMillis());
        sampleDownBytes.set(0);
        sampleUpBytes.set(0);
    }

    public void acquireDownload(int bytes) {
        if (bytes <= 0) return;
        record(bytes, true);
        throttle(bytes, true);
    }

    public void acquireUpload(int bytes) {
        if (bytes <= 0) return;
        record(bytes, false);
        throttle(bytes, false);
    }

    private void record(int bytes, boolean download) {
        long now = System.currentTimeMillis();
        if (download) {
            totalDownBytes.addAndGet(bytes);
            sampleDownBytes.addAndGet(bytes);
        } else {
            totalUpBytes.addAndGet(bytes);
            sampleUpBytes.addAndGet(bytes);
        }
        long start = sampleWindowStart.get();
        if (now - start > 5000) {
            // Best-effort rolling window reset.
            if (sampleWindowStart.compareAndSet(start, now)) {
                sampleDownBytes.set(0);
                sampleUpBytes.set(0);
            }
        }
    }

    private void throttle(int bytes, boolean download) {
        if (!enabled) return;
        long limit = download ? downLimitBps : upLimitBps;
        if (limit <= 0) return;
        synchronized (lock) {
            long now = System.currentTimeMillis();
            if (download) {
                if (downWindowStart == 0) downWindowStart = now;
                downBytes += bytes;
                long elapsed = Math.max(1, now - downWindowStart);
                long expectedMs = (downBytes * 1000L) / limit;
                if (expectedMs > elapsed) {
                    sleepQuietly(Math.min(expectedMs - elapsed, 2000L));
                }
                // reset window every second to avoid unbounded growth
                long now2 = System.currentTimeMillis();
                if (now2 - downWindowStart >= 1000L) {
                    downWindowStart = now2;
                    downBytes = 0;
                }
            } else {
                if (upWindowStart == 0) upWindowStart = now;
                upBytes += bytes;
                long elapsed = Math.max(1, now - upWindowStart);
                long expectedMs = (upBytes * 1000L) / limit;
                if (expectedMs > elapsed) {
                    sleepQuietly(Math.min(expectedMs - elapsed, 2000L));
                }
                long now2 = System.currentTimeMillis();
                if (now2 - upWindowStart >= 1000L) {
                    upWindowStart = now2;
                    upBytes = 0;
                }
            }
        }
    }

    private static void sleepQuietly(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public Snapshot snapshot() {
        Snapshot s = new Snapshot();
        s.enabled = enabled;
        s.downloadLimitBps = downLimitBps;
        s.uploadLimitBps = upLimitBps;
        s.totalDownBytes = totalDownBytes.get();
        s.totalUpBytes = totalUpBytes.get();
        long start = sampleWindowStart.get();
        long elapsedMs = Math.max(1, System.currentTimeMillis() - start);
        s.currentDownBps = (sampleDownBytes.get() * 1000L) / elapsedMs;
        s.currentUpBps = (sampleUpBytes.get() * 1000L) / elapsedMs;
        s.windowMillis = elapsedMs;
        return s;
    }

    public static final class Snapshot {
        public boolean enabled;
        public long downloadLimitBps;
        public long uploadLimitBps;
        public long totalDownBytes;
        public long totalUpBytes;
        public long currentDownBps;
        public long currentUpBps;
        public long windowMillis;
    }
}
