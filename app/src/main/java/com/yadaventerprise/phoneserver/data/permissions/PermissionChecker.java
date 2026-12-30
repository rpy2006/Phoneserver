package com.yadaventerprise.phoneserver.data.permissions;

import android.content.Context;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.service.BatteryOptimizationHelper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reads live OS permission state and keeps the last-known grant snapshot. */
public final class PermissionChecker {

    private PermissionChecker() {
    }

    public static final class Evaluation {
        public final PermissionItem item;
        public final PermissionState state;
        public final long checkedAtMillis;
        public final String explanation;

        private Evaluation(PermissionItem item, PermissionState state, long checkedAtMillis) {
            this.item = item;
            this.state = state;
            this.checkedAtMillis = checkedAtMillis;
            this.explanation = PermissionEvaluator.explanation(item, state);
        }

        public boolean isGranted() {
            return state.isGranted();
        }
    }

    public static List<Evaluation> evaluateAll(Context context) {
        long now = System.currentTimeMillis();
        List<Evaluation> out = new ArrayList<>();
        for (PermissionItem item : PermissionInventory.items()) {
            out.add(evaluate(context, item, now));
        }
        return Collections.unmodifiableList(out);
    }

    public static Evaluation evaluate(Context context, PermissionItem item) {
        return evaluate(context, item, System.currentTimeMillis());
    }

    private static Evaluation evaluate(Context context, PermissionItem item, long now) {
        PermissionState state;
        if (!item.appliesToSdk(android.os.Build.VERSION.SDK_INT)) {
            state = PermissionState.NOT_APPLICABLE;
        } else if (item.kind() == PermissionItem.Kind.INSTALL_TIME) {
            state = PermissionEvaluator.installTimeState();
        } else {
            boolean granted = isGranted(context, item);
            boolean requestedBefore = PermissionStore.wasRequested(context, item.id());
            boolean showRationale = showRationale(context, item);
            boolean batteryExempt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context);
            state = PermissionEvaluator.resolve(item, android.os.Build.VERSION.SDK_INT,
                    granted, requestedBefore, showRationale, batteryExempt);
        }
        return new Evaluation(item, state, now);
    }

    public static boolean isGranted(Context context, PermissionItem item) {
        if (item == null) return false;
        switch (item.kind()) {
            case INSTALL_TIME:
                return true;
            case SPECIAL_SETTINGS:
                if (PermissionInventory.ID_BATTERY.equals(item.id())) {
                    return BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context);
                }
                if (PermissionInventory.ID_ALL_FILES.equals(item.id())) {
                    return ContentStore.hasFullStorageAccess(context);
                }
                return false;
            case RUNTIME:
            default:
                for (String permission : item.runtimePermissions()) {
                    if (ContextCompat.checkSelfPermission(context, permission)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        return false;
                    }
                }
                return true;
        }
    }

    public static boolean isGranted(Context context, String id) {
        return isGranted(context, PermissionInventory.find(id));
    }

    public static boolean showRationale(Context context, PermissionItem item) {
        if (!(context instanceof android.app.Activity)
                || item == null || item.kind() != PermissionItem.Kind.RUNTIME) return false;
        android.app.Activity activity = (android.app.Activity) context;
        try {
            for (String permission : item.runtimePermissions()) {
                if (ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) return true;
            }
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    /**
     * Rechecks every permission, persists the checked timestamp and grant snapshot,
     * and returns ids of essential permissions newly revoked since the last check.
     */
    public static Set<String> recheck(Context context) {
        List<Evaluation> evaluations = evaluateAll(context);
        Set<String> granted = new HashSet<>();
        for (Evaluation evaluation : evaluations) {
            if (evaluation.isGranted()) granted.add(evaluation.item.id());
        }
        Set<String> previous = PermissionStore.grantedSnapshot(context);
        Set<String> revoked = new HashSet<>();
        for (PermissionItem item : PermissionInventory.items()) {
            if (!item.appliesToSdk(android.os.Build.VERSION.SDK_INT)
                    || item.kind() == PermissionItem.Kind.INSTALL_TIME) continue;
            if (previous.contains(item.id()) && !granted.contains(item.id())) {
                revoked.add(item.id());
            }
        }
        PermissionStore.saveGrantedSnapshot(context, granted);
        PermissionStore.saveLastChecked(context, System.currentTimeMillis());
        if (revoked.isEmpty()) {
            PermissionStore.clearPendingRevocation(context);
        } else if (!revoked.equals(PermissionStore.pendingRevocation(context))) {
            PermissionStore.savePendingRevocation(context, revoked);
        }
        return Collections.unmodifiableSet(revoked);
    }

    /** True when an essential permission is currently unavailable. */
    public static boolean hasEssentialDenial(Context context) {
        for (Evaluation evaluation : evaluateAll(context)) {
            if (PermissionEvaluator.isEssentialAndUnavailable(evaluation.item, evaluation.state)) {
                return true;
            }
        }
        return false;
    }
}
