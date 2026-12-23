package com.yadaventerprise.phoneserver.data.modules.qr;

import static org.junit.Assert.*;

import org.junit.Test;

public class QrPolicyTest {

    @Test
    public void validId_acceptsSafeIds() {
        assertTrue(QrPolicy.validId("abc_123-XYZ"));
        assertFalse(QrPolicy.validId(""));
        assertFalse(QrPolicy.validId("../bad"));
        assertFalse(QrPolicy.validId("has space"));
    }

    @Test
    public void normalizeContent_stripsControlCharsAndBounds() {
        assertEquals("hello", QrPolicy.normalizeContent(" hello "));
        assertEquals("ab", QrPolicy.normalizeContent("a\u0000b"));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < QrPolicy.CONTENT_MAX + 20; i++) longText.append('x');
        assertEquals(QrPolicy.CONTENT_MAX, QrPolicy.normalizeContent(longText.toString()).length());
    }

    @Test
    public void clampSizeAndMargin() {
        assertEquals(QrPolicy.DEFAULT_SIZE, QrPolicy.clampSize(0));
        assertEquals(QrPolicy.MIN_SIZE, QrPolicy.clampSize(10));
        assertEquals(QrPolicy.MAX_SIZE, QrPolicy.clampSize(99999));
        assertEquals(QrPolicy.DEFAULT_MARGIN, QrPolicy.clampMargin(-1));
        assertEquals(QrPolicy.MAX_MARGIN, QrPolicy.clampMargin(99));
    }
}
