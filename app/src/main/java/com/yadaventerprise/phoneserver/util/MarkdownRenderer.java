package com.yadaventerprise.phoneserver.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small, dependency-free Markdown to HTML renderer for the document preview
 * screen. It supports the constructs that matter for notes and READMEs:
 * headings, bold/italic, inline code, fenced code, lists, quotes, links and
 * horizontal rules. Everything else is shown as escaped text.
 *
 * <p>Input is HTML-escaped before formatting, so a Markdown file cannot inject
 * markup into the preview. Links are limited to http(s), mailto and anchors.</p>
 */
public final class MarkdownRenderer {

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern UNORDERED = Pattern.compile("^\\s*[-*+]\\s+(.*)$");
    private static final Pattern ORDERED = Pattern.compile("^\\s*(\\d+)\\.\\s+(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^\\s*>\\s?(.*)$");
    private static final Pattern RULE = Pattern.compile("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$");
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\(([^)\\s]+)\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)");
    private static final Pattern STRONG_STARS = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern STRONG_UNDERSCORES = Pattern.compile("__(.+?)__");
    private static final Pattern STRIKE = Pattern.compile("~~(.+?)~~");
    private static final Pattern CODE_SPAN = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern EM_STARS = Pattern.compile("\\*([^*\\n]+)\\*");
    private static final Pattern EM_UNDERSCORES = Pattern.compile("(?<![A-Za-z0-9])_([^_\\n]+)_(?![A-Za-z0-9])");

    private MarkdownRenderer() {
    }

    public static String toHtml(String markdown) {
        if (markdown == null) return "";
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder html = new StringBuilder(markdown.length() + 64);
        boolean inFence = false;
        boolean first = true;
        for (String raw : lines) {
            String line = raw;
            String trimmed = line.trim();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence;
                first = false;
                continue;
            }
            if (!first) html.append("<br>");
            first = false;
            if (inFence) {
                html.append("<tt>").append(escape(line)).append("</tt>");
                continue;
            }
            if (trimmed.isEmpty()) continue;
            if (RULE.matcher(line).matches()) {
                html.append("────────");
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                int level = Math.min(6, heading.group(1).length());
                html.append("<h").append(level).append(">")
                        .append(inline(escape(heading.group(2))))
                        .append("</h").append(level).append(">");
                continue;
            }
            Matcher quote = QUOTE.matcher(line);
            if (quote.matches()) {
                html.append("▎ <i>").append(inline(escape(quote.group(1)))).append("</i>");
                continue;
            }
            Matcher unordered = UNORDERED.matcher(line);
            if (unordered.matches()) {
                html.append("• ").append(inline(escape(unordered.group(1))));
                continue;
            }
            Matcher ordered = ORDERED.matcher(line);
            if (ordered.matches()) {
                html.append(ordered.group(1)).append(". ")
                        .append(inline(escape(ordered.group(2))));
                continue;
            }
            html.append(inline(escape(line)));
        }
        return html.toString();
    }

    private static String inline(String escaped) {
        String text = escaped;
        text = replaceImages(text);
        text = replaceLinks(text);
        text = replace(text, CODE_SPAN, "<tt>$1</tt>");
        text = replace(text, STRONG_STARS, "<b>$1</b>");
        text = replace(text, STRONG_UNDERSCORES, "<b>$1</b>");
        text = replace(text, STRIKE, "<strike>$1</strike>");
        text = replace(text, EM_STARS, "<i>$1</i>");
        text = replace(text, EM_UNDERSCORES, "<i>$1</i>");
        return text;
    }

    private static String replaceImages(String text) {
        Matcher m = IMAGE.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1)));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String replaceLinks(String text) {
        Matcher m = LINK.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String label = m.group(1);
            String url = m.group(2);
            String replacement = isSafeUrl(url)
                    ? "<a href=\"" + url + "\">" + label + "</a>"
                    : label;
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static boolean isSafeUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(java.util.Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("mailto:") || lower.startsWith("#");
    }

    private static String replace(String text, Pattern pattern, String replacement) {
        return pattern.matcher(text).replaceAll(replacement);
    }

    static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }
}
