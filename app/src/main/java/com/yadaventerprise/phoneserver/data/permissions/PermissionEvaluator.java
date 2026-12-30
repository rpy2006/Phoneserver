package com.yadaventerprise.phoneserver.data.permissions;

import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Kind;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Requirement;

/** Pure, version-aware state computation for permission onboarding and the manager. */
public final class PermissionEvaluator {

    private PermissionEvaluator() {
    }

    /**
     * Computes the state for a configurable permission.
     *
     * @param item              the inventory entry
     * @param granted           true when all runtime permissions / the special access are granted
     * @param requestedBefore   true when the user has already been asked or sent to Settings
     * @param showRationale     Android's shouldShowRequestPermissionRationale for runtime permissions
     * @param batteryExempt     true when Doze exemption is active (battery entry only)
     */
    public static PermissionState resolve(PermissionItem item, int sdk, boolean granted,
            boolean requestedBefore, boolean showRationale, boolean batteryExempt) {
        if (!item.appliesToSdk(sdk)) {
            return PermissionState.NOT_APPLICABLE;
        }
        if (item.kind() == Kind.INSTALL_TIME) {
            return PermissionState.GRANTED;
        }
        if (granted) {
            return PermissionState.GRANTED;
        }
        if (PermissionInventory.ID_BATTERY.equals(item.id())) {
            return item.requirement() == Requirement.OPTIONAL && !requestedBefore
                    ? PermissionState.OPTIONAL
                    : PermissionState.RESTRICTED_BY_ANDROID;
        }
        if (item.kind() == Kind.SPECIAL_SETTINGS) {
            return item.requirement() == Requirement.OPTIONAL && !requestedBefore
                    ? PermissionState.OPTIONAL
                    : PermissionState.NOT_GRANTED;
        }
        if (!requestedBefore && item.requirement() == Requirement.OPTIONAL) {
            return PermissionState.OPTIONAL;
        }
        if (requestedBefore && !showRationale) {
            return PermissionState.PERMANENTLY_DENIED;
        }
        if (requestedBefore) {
            return PermissionState.DENIED;
        }
        return PermissionState.NOT_GRANTED;
    }

    /** Install-time permissions are granted by the system; no runtime prompt exists. */
    public static PermissionState installTimeState() {
        return PermissionState.GRANTED;
    }

    /** Short, actionable explanation for a state without exposing system settings silently. */
    public static String explanation(PermissionItem item, PermissionState state) {
        switch (state) {
            case GRANTED:
                return item.kind() == Kind.INSTALL_TIME
                        ? "Granted automatically at install; no runtime prompt is needed."
                        : "Configured. " + item.purpose();
            case OPTIONAL:
                return "Optional — not configured yet. " + item.consequence();
            case NOT_GRANTED:
                return item.consequence();
            case DENIED:
                return "You denied this permission. " + item.consequence()
                        + " You can allow it from the setup flow.";
            case PERMANENTLY_DENIED:
                return "Denied with 'Don't ask again' (or restricted by Android). "
                        + item.consequence() + " Open Android Settings to change it.";
            case RESTRICTED_BY_ANDROID:
                return "Android battery optimization is active for PhoneServer. "
                        + item.consequence() + " Open Battery settings to exempt the app.";
            case NOT_APPLICABLE:
            default:
                return "Not applicable on this Android version.";
        }
    }

    /** True when a state represents an essential capability that is unavailable. */
    public static boolean isEssentialAndUnavailable(PermissionItem item, PermissionState state) {
        return item.requirement() == Requirement.REQUIRED && !state.isGranted();
    }
}
