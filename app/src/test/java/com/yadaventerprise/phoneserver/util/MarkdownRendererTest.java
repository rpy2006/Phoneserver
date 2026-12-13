package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MarkdownRendererTest {

    @Test
    public void rendersHeadingsListsAndEmphasis() {
        String html = MarkdownRenderer.toHtml(
                "# Title\n\nIntro with **bold** and *italic* and `code`.\n\n- one\n- two\n\n1. first\n");
        assertTrue(html.contains("<h1>Title</h1>"));
        assertTrue(html.contains("<b>bold</b>"));
        assertTrue(html.contains("<i>italic</i>"));
        assertTrue(html.contains("<tt>code</tt>"));
        assertTrue(html.contains("• one"));
        assertTrue(html.contains("1. first"));
    }

    @Test
    public void escapesRawHtmlAndScripts() {
        String html = MarkdownRenderer.toHtml("<script>alert(1)</script>\n<img src=x onerror=y>");
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<img"));
        assertTrue(html.contains("&lt;script&gt;"));
    }

    @Test
    public void onlyAllowsSafeLinks() {
        String safe = MarkdownRenderer.toHtml("[site](https://example.com/a?b=1&c=2)");
        assertTrue(safe.contains("href=\"https://example.com/a?b=1&amp;c=2\"") || safe.contains("href=\"https://example.com/a?b=1&c=2\""));

        String unsafe = MarkdownRenderer.toHtml("[bad](javascript:alert(1))");
        assertFalse(unsafe.contains("javascript:"));
        assertFalse(unsafe.contains("<a "));
        assertTrue(unsafe.contains("bad"));
    }

    @Test
    public void rendersQuotesAndFencesAsText() {
        String html = MarkdownRenderer.toHtml("> quoted\n\n```\ncode <tag>\n```");
        assertTrue(html.contains("quoted"));
        assertTrue(html.contains("code &lt;tag&gt;"));
        assertFalse(html.contains("<tag>"));
    }

    @Test
    public void handlesNullAndEmptyInput() {
        assertTrue(MarkdownRenderer.toHtml(null).isEmpty());
        assertTrue(MarkdownRenderer.toHtml("").isEmpty());
    }
}
