package com.yadaventerprise.phoneserver.data.monitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;

public class ResourceMonitorTest {

    @Test
    public void formatBytesHandlesUnits() {
        assertEquals("0 B", ResourceMonitor.formatBytes(0));
        assertEquals("1.0 KB", ResourceMonitor.formatBytes(1024));
        assertEquals("1.0 MB", ResourceMonitor.formatBytes(1024 * 1024));
        assertEquals("Unavailable", ResourceMonitor.formatBytes(-1));
    }

    @Test
    public void formatRateUsesPerSecond() {
        assertEquals("1.0 KB/s", ResourceMonitor.formatRate(1024));
        assertEquals("Unavailable", ResourceMonitor.formatRate(-1));
    }

    @Test
    public void safeFolderSizeCountsFilesBounded() throws Exception {
        File dir = new File("build/tmp/monitor-test-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, "a.txt"))) {
            out.write(new byte[128]);
        }
        File sub = new File(dir, "sub");
        assertTrue(sub.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(sub, "b.txt"))) {
            out.write(new byte[64]);
        }
        long size = ResourceMonitor.safeFolderSize(dir, 2, 100);
        assertEquals(192L, size);
        long shallow = ResourceMonitor.safeFolderSize(dir, 0, 100);
        assertEquals(128L, shallow);
    }
}
