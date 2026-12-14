package com.yadaventerprise.phoneserver.data.storage;

/** Pure result check for a local HTTP Range probe. */
public final class ExternalRangeVerifier {

    private ExternalRangeVerifier() {
    }

    public static boolean isRangeOk(int statusCode, String contentRange, String acceptRanges, int bytesRead) {
        if (statusCode != 206 || bytesRead <= 0) return false;
        if (contentRange == null || !contentRange.trim().toLowerCase(java.util.Locale.US).startsWith("bytes ")) return false;
        if (acceptRanges == null || !acceptRanges.toLowerCase(java.util.Locale.US).contains("bytes")) return false;
        return parseFirstByte(contentRange) == 0;
    }

    /** Returns the first byte from a valid {@code bytes start-end/total} header, or -1. */
    public static long parseFirstByte(String contentRange) {
        if (contentRange == null) return -1;
        String value = contentRange.trim();
        if (!value.toLowerCase(java.util.Locale.US).startsWith("bytes ")) return -1;
        String range = value.substring(6).trim();
        int slash = range.indexOf('/');
        if (slash <= 0) return -1;
        int dash = range.indexOf('-');
        if (dash <= 0 || dash >= slash) return -1;
        try {
            return Long.parseLong(range.substring(0, dash).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
