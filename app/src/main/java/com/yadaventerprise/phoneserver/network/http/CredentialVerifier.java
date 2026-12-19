package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import android.util.Base64;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.nio.charset.StandardCharsets;

/**
 * Single place that verifies the shared access password and binds HTTP Basic
 * credentials to the configured username.
 *
 * <p>The {@code ?pw=} transport is legacy and disabled by default because it
 * leaks credentials into browser history, Referer headers and proxy logs. It
 * can be re-enabled deliberately for old clients; even then it is never used
 * by the app itself. No method here logs or persists credential material.
 */
public final class CredentialVerifier {

    public static final String HEADER_PASSWORD = "x-auth-password";
    public static final String HEADER_USERNAME = "x-auth-username";
    public static final String QUERY_PASSWORD = "pw";

    private CredentialVerifier() {
    }

    public static final class Basic {
        public final String username;
        public final String password;

        Basic(String username, String password) {
            this.username = username;
            this.password = password;
        }
    }

    public static Basic basic(SimpleHttpServer.Request req) {
        String auth = req == null ? null : req.headers.get("authorization");
        if (auth == null || auth.length() < 6 || !auth.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        try {
            byte[] decoded = Base64.decode(auth.substring(6).trim(), Base64.DEFAULT);
            String userPass = new String(decoded, StandardCharsets.UTF_8);
            int colon = userPass.indexOf(':');
            if (colon < 0) return new Basic("", userPass);
            return new Basic(userPass.substring(0, colon), userPass.substring(colon + 1));
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Password from the preferred header. */
    public static String headerPassword(SimpleHttpServer.Request req) {
        return req == null ? null : req.headers.get(HEADER_PASSWORD);
    }

    /** Password from the legacy query string, only when explicitly enabled. */
    public static String queryPassword(Context context, SimpleHttpServer.Request req) {
        if (req == null || !ContentStore.getAllowQueryPassword(context)) return null;
        return req.query.get(QUERY_PASSWORD);
    }

    /** True when a request tried the legacy query transport while it is disabled. */
    public static boolean rejectedQueryPassword(Context context, SimpleHttpServer.Request req) {
        return req != null && req.query.containsKey(QUERY_PASSWORD)
                && !ContentStore.getAllowQueryPassword(context);
    }

    /**
     * Returns true when the supplied credential matches the stored password and,
     * for Basic auth, the configured username. Empty stored password means no
     * password is configured; callers decide whether that permits access.
     */
    public static boolean verify(Context context, SimpleHttpServer.Request req) {
        String stored = ContentStore.getPassword(context);
        if (stored == null || stored.isEmpty()) return false;

        String headerUser = req == null ? null : req.headers.get(HEADER_USERNAME);
        if (headerUser != null && !headerUser.isEmpty() && !usernameMatches(context, headerUser)) {
            return false;
        }

        if (TokenUtil.constantTimeEquals(stored, headerPassword(req))) return true;
        String queryPassword = queryPassword(context, req);
        if (TokenUtil.constantTimeEquals(stored, queryPassword)) return true;

        Basic basic = basic(req);
        if (basic == null) return false;
        if (!usernameMatches(context, basic.username)) return false;
        return TokenUtil.constantTimeEquals(stored, basic.password);
    }

    /** An unset username does not constrain authentication. */
    public static boolean usernameMatches(Context context, String supplied) {
        String configured = ContentStore.getUsername(context);
        if (configured == null || configured.isEmpty()) return true;
        return TokenUtil.constantTimeEquals(configured, supplied);
    }
}
