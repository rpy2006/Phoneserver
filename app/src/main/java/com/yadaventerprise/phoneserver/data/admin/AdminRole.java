package com.yadaventerprise.phoneserver.data.admin;

import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class AdminRole {
    public static final String SUPER_ADMIN = "super_admin";
    public static final String ADMINISTRATOR = "administrator";
    public static final String DEVELOPER = "developer";
    public static final String SECURITY_MANAGER = "security_manager";
    public static final String PUBLISHER_MANAGER = "publisher_manager";
    public static final String VIEWER = "viewer";

    private static final Set<String> VALUES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            SUPER_ADMIN, RemoteRole.OWNER, ADMINISTRATOR, DEVELOPER, SECURITY_MANAGER,
            PUBLISHER_MANAGER, VIEWER)));

    private static final Set<String> ALL_PERMISSIONS = union(
            TokenPolicy.allPermissions(), RemotePermissions.ALL);

    private AdminRole() {
    }

    public static boolean isValid(String value) {
        return value != null && VALUES.contains(value);
    }

    public static String normalize(String value) {
        return isValid(value) ? value : VIEWER;
    }

    public static String displayName(String value) {
        String role = normalize(value);
        if (SUPER_ADMIN.equals(role) || RemoteRole.OWNER.equals(role)) return "Super Admin";
        if (ADMINISTRATOR.equals(role)) return "Administrator";
        if (DEVELOPER.equals(role)) return "Developer";
        if (SECURITY_MANAGER.equals(role)) return "Security Manager";
        if (PUBLISHER_MANAGER.equals(role)) return "Publisher Manager";
        return "Read-only Viewer";
    }

    public static Set<String> allPermissions() {
        return ALL_PERMISSIONS;
    }

    public static Set<String> permissionsForRole(String value) {
        String role = normalize(value);
        Set<String> result = new LinkedHashSet<>();
        if (SUPER_ADMIN.equals(role) || RemoteRole.OWNER.equals(role)) {
            result.addAll(ALL_PERMISSIONS);
            return result;
        }
        if (ADMINISTRATOR.equals(role)) {
            result.addAll(ALL_PERMISSIONS);
            result.remove(TokenPolicy.AI_ACTIONS);
            result.remove(TokenPolicy.AI_SETTINGS_WRITE);
            result.remove(RemotePermissions.ROLES_WRITE);
            return result;
        }
        if (DEVELOPER.equals(role)) {
            addReads(result);
            addAll(result, TokenPolicy.PROJECTS_WRITE, TokenPolicy.DATABASES_WRITE,
                    TokenPolicy.FILES_WRITE, TokenPolicy.DEVELOPER_WRITE,
                    TokenPolicy.WEBHOOKS_READ, TokenPolicy.WEBHOOKS_WRITE,
                    TokenPolicy.TASKS_READ, TokenPolicy.TASKS_WRITE,
                    TokenPolicy.TOKENS_MANAGE, TokenPolicy.AI_USE, TokenPolicy.AI_ACTIONS,
                    TokenPolicy.AI_SETTINGS_READ, TokenPolicy.AI_SETTINGS_WRITE,
                    RemotePermissions.DEVICES_READ, RemotePermissions.FILES_READ,
                    RemotePermissions.FILES_WRITE, RemotePermissions.SETTINGS_READ);
            return result;
        }
        if (SECURITY_MANAGER.equals(role)) {
            addReads(result);
            addAll(result, TokenPolicy.SYSTEM_READ, TokenPolicy.SYSTEM_WRITE,
                    TokenPolicy.TOKENS_MANAGE, TokenPolicy.SHARING_READ,
                    TokenPolicy.SHARING_WRITE, RemotePermissions.DEVICES_READ,
                    RemotePermissions.DEVICES_WRITE, RemotePermissions.PAIRING,
                    RemotePermissions.USERS_READ, RemotePermissions.USERS_WRITE,
                    RemotePermissions.ROLES_READ, RemotePermissions.AUDIT_READ,
                    RemotePermissions.FILES_READ, RemotePermissions.SETTINGS_READ);
            return result;
        }
        if (PUBLISHER_MANAGER.equals(role)) {
            addReads(result);
            addAll(result, TokenPolicy.ADS_READ, TokenPolicy.ADS_WRITE,
                    TokenPolicy.MAIL_READ, TokenPolicy.MAIL_WRITE,
                    TokenPolicy.ANALYTICS_READ, TokenPolicy.TASKS_READ,
                    TokenPolicy.TASKS_WRITE, TokenPolicy.FILES_READ,
                    TokenPolicy.FILES_WRITE, TokenPolicy.SHARING_READ,
                    TokenPolicy.SHARING_WRITE, RemotePermissions.FILES_READ,
                    RemotePermissions.FILES_WRITE, RemotePermissions.SETTINGS_READ);
            return result;
        }
        addReads(result);
        return result;
    }

    private static void addReads(Set<String> result) {
        addAll(result, TokenPolicy.DASHBOARD_READ, TokenPolicy.SYSTEM_READ,
                TokenPolicy.PROJECTS_READ, TokenPolicy.DATABASES_READ,
                TokenPolicy.FILES_READ, TokenPolicy.BACKUPS_READ,
                TokenPolicy.MAIL_READ, TokenPolicy.SHARING_READ,
                TokenPolicy.ADS_READ, TokenPolicy.ANALYTICS_READ,
                TokenPolicy.WEBHOOKS_READ, TokenPolicy.TASKS_READ,
                TokenPolicy.DEVICES_READ, TokenPolicy.SYNC_READ,
                TokenPolicy.DEVELOPER_READ, TokenPolicy.AI_USE,
                TokenPolicy.AI_SETTINGS_READ, RemotePermissions.DASHBOARD,
                RemotePermissions.DEVICES_READ, RemotePermissions.FILES_READ,
                RemotePermissions.AUDIT_READ, RemotePermissions.SETTINGS_READ,
                RemotePermissions.USERS_READ, RemotePermissions.ROLES_READ);
    }

    private static void addAll(Set<String> target, String... values) {
        for (String value : values) {
            if (value != null) target.add(value);
        }
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> result = new LinkedHashSet<>(first);
        result.addAll(second);
        return Collections.unmodifiableSet(result);
    }
}
