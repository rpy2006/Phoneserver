package com.yadaventerprise.phoneserver.data.modules.dbbrowser;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.security.SqlGuard;
import java.util.regex.Pattern;

/** Validation for saved DB browser queries. Execution still goes through SqlGuard/DatabaseManager. */
public final class DbBrowserPolicy {
    public static final int NAME_MAX = 80;
    public static final int SQL_MAX = 4000;
    public static final int MAX_SAVED = 100;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private DbBrowserPolicy() {}

    public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    public static String normalizeName(String name) {
        String text = SystemLogSanitizer.sanitize(name == null ? "" : name).replaceAll("<[^>]*>", "").trim();
        return text.length() > NAME_MAX ? text.substring(0, NAME_MAX) : text;
    }

    public static String normalizeSql(String sql) {
        String value = sql == null ? "" : sql.trim();
        if (value.length() > SQL_MAX) value = value.substring(0, SQL_MAX);
        return value;
    }

    /** Validates using the existing SQL guard. Returns null when valid, else a safe message. */
    public static String validateSql(String sql, boolean allowWrite) {
        SqlGuard.Result result = SqlGuard.inspect(sql, allowWrite);
        if (result == null || result.isOk()) return null;
        String msg = result.reason;
        if (msg == null || msg.isEmpty()) return "invalid SQL";
        return SystemLogSanitizer.sanitize(msg);
    }
}
