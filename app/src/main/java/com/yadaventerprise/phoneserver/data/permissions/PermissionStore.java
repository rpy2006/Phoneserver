package com.yadaventerprise.phoneserver.data.permissions;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Persistent onboarding state and last-known permission snapshot. */
public final class PermissionStore {

    private static final String PREFS = "permission_setup_prefs";
    private static final String ONBOARDING_SEEN = "onboarding_seen";
    private static final String ONBOARDING_COMPLETED = "onboarding_completed";
    private static final String LAST_CHECKED = "last_checked_millis";
    private static final String REQUESTED_PREFIX = "requested_";
    private static final String GRANTED_SNAPSHOT = "granted_snapshot";
    private static final String PENDING_REVOCATION = "pending_revocation";

    private PermissionStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isOnboardingSeen(Context context) {
        return prefs(context).getBoolean(ONBOARDING_SEEN, false);
    }

    /** Marks the first-launch popup as shown or dismissed so it never repeats. */
    public static void markOnboardingSeen(Context context) {
        prefs(context).edit().putBoolean(ONBOARDING_SEEN, true).apply();
    }

    public static boolean isOnboardingCompleted(Context context) {
        return prefs(context).getBoolean(ONBOARDING_COMPLETED, false);
    }

    public static void markOnboardingCompleted(Context context) {
        prefs(context).edit()
                .putBoolean(ONBOARDING_COMPLETED, true)
                .putBoolean(ONBOARDING_SEEN, true)
                .apply();
    }

    public static boolean wasRequested(Context context, String id) {
        return prefs(context).getBoolean(REQUESTED_PREFIX + id, false);
    }

    public static void markRequested(Context context, String id) {
        prefs(context).edit().putBoolean(REQUESTED_PREFIX + id, true).apply();
    }

    public static long lastCheckedMillis(Context context) {
        return prefs(context).getLong(LAST_CHECKED, 0L);
    }

    public static void saveLastChecked(Context context, long timestampMillis) {
        prefs(context).edit().putLong(LAST_CHECKED, timestampMillis).apply();
    }

    public static Set<String> grantedSnapshot(Context context) {
        return new HashSet<>(prefs(context).getStringSet(GRANTED_SNAPSHOT, Collections.emptySet()));
    }

    public static void saveGrantedSnapshot(Context context, Set<String> granted) {
        prefs(context).edit().putStringSet(GRANTED_SNAPSHOT, new HashSet<>(granted)).apply();
    }

    /** Ids of essential permissions revoked since the previous successful check. */
    public static Set<String> pendingRevocation(Context context) {
        Set<String> raw = prefs(context).getStringSet(PENDING_REVOCATION, Collections.emptySet());
        Set<String> out = new HashSet<>();
        for (String entry : raw) {
            if (entry != null && !entry.isEmpty()) out.add(entry);
        }
        return out;
    }

    public static void savePendingRevocation(Context context, Set<String> revokedIds) {
        prefs(context).edit().putStringSet(PENDING_REVOCATION, new HashSet<>(revokedIds)).apply();
    }

    public static void clearPendingRevocation(Context context) {
        prefs(context).edit().remove(PENDING_REVOCATION).apply();
    }

    /** Test/refresh helper: resets onboarding and revocation state without touching OS grants. */
    public static void reset(Context context) {
        prefs(context).edit().clear().apply();
    }
}
