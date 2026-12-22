package com.yadaventerprise.phoneserver.data.modules.downloads;

import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Validation policy shared by the Download Manager API and UI. */
public final class DownloadPolicy {

    public static final int MAX_URL_LENGTH = 2048;
    public static final int MAX_NAME_LENGTH = 120;
    public static final long MAX_DOWNLOAD_BYTES = 512L * 1024L * 1024L;
    public static final int MAX_ACTIVE_DOWNLOADS = 20;

    private DownloadPolicy() {
    }

    /** Validates URL syntax and literal hosts; returns the trimmed URL. */
    public static String validateUrl(String raw) {
        if (raw == null) throw new IllegalArgumentException("download URL is required");
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_URL_LENGTH) {
            throw new IllegalArgumentException("download URL is invalid or too long");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7f) throw new IllegalArgumentException("download URL contains invalid characters");
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("download URL is malformed");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("only http and https downloads are allowed");
        }
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isEmpty()) {
            throw new IllegalArgumentException("download URL credentials are not allowed");
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("download URL host is missing");
        }
        if (uri.getPort() < -1 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("download URL port is invalid");
        }
        try {
            new URL(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("download URL is malformed");
        }
        if (isLiteralHostBlocked(host)) {
            throw new IllegalArgumentException("download destination is not allowed");
        }
        return value;
    }

    /** Resolves DNS on a worker thread and rejects loopback/link-local targets. */
    public static void assertSafeResolve(String url) {
        String validated = validateUrl(url);
        String host;
        try {
            host = new URI(validated).getHost();
        } catch (Exception e) {
            throw new IllegalArgumentException("download URL is malformed");
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (Exception e) {
            throw new IllegalArgumentException("download host could not be resolved");
        }
        if (addresses == null || addresses.length == 0) {
            throw new IllegalArgumentException("download host could not be resolved");
        }
        for (InetAddress address : addresses) {
            if (isBlockedAddress(address)) {
                throw new IllegalArgumentException("download destination is not allowed");
            }
        }
    }

    public static boolean isLiteralHostBlocked(String host) {
        if (host == null) return true;
        String lower = host.toLowerCase(Locale.US);
        if (lower.equals("localhost") || lower.endsWith(".localhost")) return true;
        if (lower.equals("metadata") || lower.equals("metadata.google.internal")
                || lower.equals("instance-data") || lower.endsWith(".metadata.google.internal")) {
            return true;
        }
        if (lower.startsWith("[")) lower = lower.substring(1);
        if (lower.endsWith("]")) lower = lower.substring(0, lower.length() - 1);
        try {
            return isBlockedAddress(InetAddress.getByName(lower));
        } catch (Exception ignored) {
            return false; // hostname, checked by assertSafeResolve at transfer time
        }
    }

    public static boolean isBlockedAddress(InetAddress address) {
        if (address == null) return true;
        if (address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        String ip = address.getHostAddress();
        if (ip == null) return true;
        String lower = ip.toLowerCase(Locale.US);
        return lower.startsWith("169.254.") || lower.startsWith("0.") || lower.equals("::")
                || lower.startsWith("fe80:") || lower.startsWith("::ffff:127.");
    }

    /** Derives a safe, bounded filename from the requested name or URL path. */
    public static String safeName(String requested, String validatedUrl) {
        String candidate = requested;
        if (candidate == null || candidate.trim().isEmpty()) {
            candidate = "";
            try {
                String path = new URI(validatedUrl).getPath();
                if (path != null && !path.isEmpty()) {
                    int slash = path.lastIndexOf('/');
                    candidate = URLDecoder.decode(path.substring(slash + 1), StandardCharsets.UTF_8.name());
                }
            } catch (Exception ignored) {
            }
        }
        String safe = PathGuard.sanitizeFileName(candidate);
        if (PathGuard.isHidden(safe)) safe = "file_" + safe;
        if (safe.length() > MAX_NAME_LENGTH) safe = safe.substring(0, MAX_NAME_LENGTH);
        return safe.isEmpty() ? "download" : safe;
    }

    /** Resolves a destination under the module download root; null when unsafe. */
    public static File resolveDestination(File root, String relativeFolder) {
        if (root == null) return null;
        String folder = PathGuard.normalizeRelative(relativeFolder);
        if (folder == null) return null;
        return PathGuard.safeResolve(root, folder);
    }
}
