package com.yadaventerprise.phoneserver.data.modules.website;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Slug, asset path, extension and visibility validation for hosted sites. */
public final class WebsiteHostingPolicy {

    public static final String VISIBILITY_PUBLIC = "public";
    public static final String VISIBILITY_PASSWORD = "password";
    public static final String VISIBILITY_PRIVATE = "private";
    public static final Set<String> VISIBILITIES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(VISIBILITY_PUBLIC, VISIBILITY_PASSWORD, VISIBILITY_PRIVATE)));

    private static final Set<String> ALLOWED_EXTENSIONS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("html", "htm", "css", "js", "json", "txt", "md",
                    "png", "jpg", "jpeg", "gif", "webp", "ico", "woff", "woff2",
                    "mp3", "mp4", "ogg", "wav")));

    private static final String CSP =
            "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                    + "img-src 'self' data:; media-src 'self'; object-src 'none'; "
                    + "connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    private WebsiteHostingPolicy() {
    }

    public static String contentSecurityPolicy() {
        return CSP;
    }

    public static String normalizeSlug(String slug) {
        if (slug == null) return "";
        String value = slug.trim().toLowerCase(Locale.US);
        if (value.isEmpty() || value.length() > 32) return "";
        if (!value.matches("[a-z0-9][a-z0-9-]*[a-z0-9]") && !value.matches("[a-z0-9]")) return "";
        return value;
    }

    public static boolean isValidSlug(String slug) {
        return slug != null && slug.equals(normalizeSlug(slug));
    }

    public static String normalizeVisibility(String visibility) {
        if (visibility == null) return "";
        String value = visibility.trim().toLowerCase(Locale.US);
        return VISIBILITIES.contains(value) ? value : "";
    }

    public static String sanitizeId(String id) {
        String value = SystemLogSanitizer.sanitize(id == null ? "" : id.trim());
        return value.matches("[A-Za-z0-9_-]{1,80}") ? value : "";
    }

    public static String sanitizeName(String name, int max) {
        String text = SystemLogSanitizer.sanitize(name == null ? "" : name.trim())
                .replaceAll("<[^>]*>", "").trim();
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** Normalises a requested asset path or returns null when unsafe. */
    public static String normalizeAssetPath(String path) {
        if (path == null) return "";
        String value = path.trim().replace('\\', '/');
        while (value.startsWith("/")) value = value.substring(1);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty()) return "index.html";
        if (value.length() > 180 || !value.matches("[A-Za-z0-9._/-]+")) return null;
        for (String segment : value.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return null;
            if (segment.startsWith(".")) return null;
            if (segment.length() > 120) return null;
        }
        return value;
    }

    public static boolean isAllowedAssetPath(String path) {
        String normalized = normalizeAssetPath(path);
        if (normalized == null) return false;
        int dot = normalized.lastIndexOf('.');
        if (dot < 0 || dot == normalized.length() - 1) return false;
        String ext = normalized.substring(dot + 1).toLowerCase(Locale.US);
        return ALLOWED_EXTENSIONS.contains(ext);
    }

    public static String mimeFor(String path) {
        String normalized = path == null ? "" : path.toLowerCase(Locale.US);
        if (normalized.endsWith(".html") || normalized.endsWith(".htm")) return "text/html; charset=utf-8";
        if (normalized.endsWith(".css")) return "text/css; charset=utf-8";
        if (normalized.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (normalized.endsWith(".json")) return "application/json; charset=utf-8";
        if (normalized.endsWith(".txt") || normalized.endsWith(".md")) return "text/plain; charset=utf-8";
        return com.yadaventerprise.phoneserver.util.MimeTypes.guess(normalized);
    }

    /** Minimal, escaped starter page created with each site. */
    public static byte[] starterPage(String name) {
        String title = escapeHtml(name.isEmpty() ? "Hosted Site" : name);
        String html = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + title + "</title><style>"
                + "body{margin:0;background:#f4f7f4;color:#1b1f1b;font-family:system-ui,sans-serif;"
                + "display:grid;place-items:center;min-height:100vh}"
                + "main{background:#fff;border:1px solid #d9e3d9;border-radius:18px;padding:32px;"
                + "max-width:520px;text-align:center}h1{color:#2e7d32;margin:0 0 8px}"
                + "p{color:#6e756e;line-height:1.5;margin:0}"
                + "</style></head><body><main><h1>" + title + "</h1>"
                + "<p>Edit index.html in Website Hosting to publish your content.</p>"
                + "</main></body></html>";
        return html.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public static String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
