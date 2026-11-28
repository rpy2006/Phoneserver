package com.yadaventerprise.phoneserver.data.admin;

public final class AdminAudit {
    public static final String LOGIN = "admin.auth.login";
    public static final String LOGIN_FAILED = "admin.auth.failed";
    public static final String LOGOUT = "admin.auth.logout";
    public static final String SESSION_REVOKED = "admin.session.revoked";
    public static final String ACCESS_DENIED = "admin.access.denied";
    public static final String USER_CREATED = "admin.user.created";
    public static final String USER_UPDATED = "admin.user.updated";
    public static final String USER_DELETED = "admin.user.deleted";
    public static final String SETTINGS_CHANGED = "admin.settings.changed";
    public static final String SERVER_CONTROL = "admin.server.control";
    public static final String FILE_CHANGED = "admin.files.changed";
    public static final String SHARING_CHANGED = "admin.sharing.changed";
    public static final String TOKEN_CHANGED = "admin.token.changed";
    public static final String WEBHOOK_CHANGED = "admin.webhook.changed";
    public static final String BACKUP_CHANGED = "admin.backup.changed";
    public static final String RESTORE_COMPLETED = "admin.restore.completed";
    public static final String CONFIG_SYNCED = "admin.config.synced";

    private AdminAudit() {
    }
}
