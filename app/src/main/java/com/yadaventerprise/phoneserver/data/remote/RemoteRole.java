package com.yadaventerprise.phoneserver.data.remote;

public final class RemoteRole {
    public static final String OWNER = "owner";
    public static final String ADMINISTRATOR = "administrator";
    public static final String MANAGER = "manager";
    public static final String VIEWER = "viewer";
    public static final String DEVICE = "device";
    public static final String SUPER_ADMIN = "super_admin";
    public static final String DEVELOPER = "developer";
    public static final String SECURITY_MANAGER = "security_manager";
    public static final String PUBLISHER_MANAGER = "publisher_manager";

    private RemoteRole() {
    }

    public static boolean isValid(String value) {
        return OWNER.equals(value) || ADMINISTRATOR.equals(value) || MANAGER.equals(value)
                || VIEWER.equals(value) || SUPER_ADMIN.equals(value) || DEVELOPER.equals(value)
                || SECURITY_MANAGER.equals(value) || PUBLISHER_MANAGER.equals(value);
    }

    public static String normalize(String value) {
        return isValid(value) ? value : VIEWER;
    }
}
