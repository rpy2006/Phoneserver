package com.yadaventerprise.phoneserver.data.storage;

import static org.junit.Assert.*;

import org.junit.Test;

public class ExternalStoragePathsTest {

    @Test
    public void joinRejectsUnsafePaths() {
        assertEquals("photos/IMG_1.jpg", ExternalStoragePaths.join("photos", "IMG_1.jpg"));
        assertEquals("1.jpg", ExternalStoragePaths.join("", "../IMG/1.jpg"));
        assertNull(ExternalStoragePaths.join("../secret", "x.txt"));
        assertNull(ExternalStoragePaths.join("ok", ""));
    }

    @Test
    public void encodeRelativePathEncodesEachSegment() {
        assertEquals("docs/my%20file%20%26%20more.txt",
                ExternalStoragePaths.encodeRelativePath("docs/my file & more.txt"));
        assertEquals("", ExternalStoragePaths.encodeRelativePath("../escape"));
    }

    @Test
    public void rangeVerifierRequiresPartialContent() {
        assertTrue(ExternalRangeVerifier.isRangeOk(206, "bytes 0-1023/5000", "bytes", 1024));
        assertFalse(ExternalRangeVerifier.isRangeOk(200, "bytes 0-1023/5000", "bytes", 1024));
        assertFalse(ExternalRangeVerifier.isRangeOk(206, "bytes 10-20/5000", "bytes", 11));
        assertEquals(0, ExternalRangeVerifier.parseFirstByte("bytes 0-99/100"));
        assertEquals(-1, ExternalRangeVerifier.parseFirstByte("nonsense"));
    }
}
