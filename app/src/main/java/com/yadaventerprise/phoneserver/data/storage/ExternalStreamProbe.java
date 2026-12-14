package com.yadaventerprise.phoneserver.data.storage;

import android.content.Context;
import com.yadaventerprise.phoneserver.security.PathGuard;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Checks an imported public file through the existing HTTP file endpoint.
 *
 * This is only a verification helper. It never serves files itself: it asks
 * /files/&lt;path&gt; for the first 1 KiB and requires the same 206/Range
 * response that video and audio players rely on.
 */
public final class ExternalStreamProbe {

    private static final int PROBE_BYTES = 1024;

    private ExternalStreamProbe() {
    }

    public static final class Result {
        public boolean ok;
        public int status;
        public int bytes;
        public String message;
    }

    public static Result probe(Context context, String relativePath) {
        Result result = new Result();
        String normalized = PathGuard.normalizeRelative(relativePath);
        if (normalized == null || normalized.isEmpty()) {
            result.message = "Import a file first";
            return result;
        }
        if (!ContentStore.getAllowRemoteAccess(context)) {
            result.message = "Enable remote file access to check streaming";
            return result;
        }
        HttpURLConnection connection = null;
        try {
            String url = "http://127.0.0.1:" + ServerService.PORT + "/files/"
                    + ExternalStoragePaths.encodeRelativePath(normalized);
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Range", "bytes=0-" + (PROBE_BYTES - 1));
            String password = ContentStore.getPassword(context);
            if (password != null && !password.isEmpty()) {
                connection.setRequestProperty("x-auth-password", password);
            }
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(4000);
            connection.setInstanceFollowRedirects(false);
            result.status = connection.getResponseCode();
            String contentRange = connection.getHeaderField("Content-Range");
            String acceptRanges = connection.getHeaderField("Accept-Ranges");
            if (result.status == HttpURLConnection.HTTP_PARTIAL) {
                try (InputStream in = connection.getInputStream()) {
                    byte[] buffer = new byte[PROBE_BYTES];
                    int read = in.read(buffer);
                    result.bytes = read > 0 ? read : 0;
                }
            }
            result.ok = ExternalRangeVerifier.isRangeOk(
                    result.status, contentRange, acceptRanges, result.bytes);
            if (result.ok) {
                result.message = "Stream check passed: 206 " + contentRange + " (" + result.bytes + " bytes read)";
            } else if (result.status == 401) {
                result.message = "Stream check failed: wrong access password";
            } else if (result.status == 416) {
                result.message = "Stream check failed: the file is empty";
            } else {
                result.message = "Stream check failed: HTTP " + result.status
                        + (result.status == 200 ? " (start the PhoneServer service and check file access)" : "");
            }
        } catch (Exception e) {
            result.message = "Stream check failed: " + (e.getMessage() == null ? "server unavailable" : e.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
        return result;
    }
}
