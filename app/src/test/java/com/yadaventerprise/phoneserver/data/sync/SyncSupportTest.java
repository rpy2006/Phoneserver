package com.yadaventerprise.phoneserver.data.sync;

import static org.junit.Assert.*;

import org.junit.Test;

public class SyncSupportTest {

    @Test
    public void validateWebDavUrlRequiresHttpOrHttps() {
        assertEquals("https://host.example/dav", SyncSupport.validateWebDavUrl("https://host.example/dav/"));
        try { SyncSupport.validateWebDavUrl("file:///sdcard"); fail(); } catch (IllegalArgumentException expected) { }
        try { SyncSupport.validateWebDavUrl("https://user:pass@example.test/dav"); fail(); } catch (IllegalArgumentException expected) { }
    }

    @Test
    public void twoWayUploadsNewLocalFiles() {
        assertTrue(SyncSupport.uploadsLocalOnlyFile(SyncConfig.MODE_UPLOAD, false));
        assertTrue(SyncSupport.uploadsLocalOnlyFile(SyncConfig.MODE_TWO_WAY, false));
        assertFalse(SyncSupport.uploadsLocalOnlyFile(SyncConfig.MODE_DOWNLOAD, false));
        assertFalse(SyncSupport.uploadsLocalOnlyFile(SyncConfig.MODE_TWO_WAY, true));
    }

    @Test
    public void conflictNamePreservesExtension() {
        String name = SyncSupport.conflictName("report.txt");
        assertTrue(name.startsWith("report (conflict-"));
        assertTrue(name.endsWith(").txt"));
    }
}
