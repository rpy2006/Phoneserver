package com.yadaventerprise.phoneserver.ui.permissions;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionEvaluator;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem;
import com.yadaventerprise.phoneserver.data.permissions.PermissionState;
import com.yadaventerprise.phoneserver.data.permissions.PermissionStore;
import com.yadaventerprise.phoneserver.util.UiIcons;
import java.util.Locale;

/** Shared view helpers for permission dialogs, setup steps and the manager. */
public final class PermissionUi {

    private PermissionUi() {
    }

    public static void applyStatusPill(TextView pill, PermissionState state) {
        if (pill == null) return;
        Context context = pill.getContext();
        int color = ContextCompat.getColor(context, state.colorRes());
        pill.setText(state.label());
        pill.setTextColor(color);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setShape(GradientDrawable.RECTANGLE);
        pillBg.setCornerRadius(context.getResources().getDimension(R.dimen.permission_dialog_padding) / 2);
        pillBg.setColor(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)));
        pill.setBackground(pillBg);
        pill.setContentDescription("Status: " + state.label());
    }

    public static String formatLastChecked(Context context, long millis) {
        if (millis <= 0L) return "Last checked: not yet";
        long minutes = Math.max(0L, (System.currentTimeMillis() - millis) / 60_000L);
        String when;
        if (minutes < 1L) when = "just now";
        else if (minutes < 60L) when = minutes + " min ago";
        else if (minutes < 1440L) when = (minutes / 60L) + " hr ago";
        else when = (minutes / 1440L) + " days ago";
        return String.format(Locale.US, "Last checked: %s", when);
    }

    /** Compact row used by the first-launch popup and the setup summary. */
    public static View compactRow(Context context, PermissionChecker.Evaluation evaluation) {
        View row = LayoutInflater.from(context).inflate(R.layout.item_permission_setup_row, null);
        ImageView icon = row.findViewById(R.id.permission_row_icon);
        icon.setImageResource(evaluation.item.iconRes());
        UiIcons.tint(icon);
        ((TextView) row.findViewById(R.id.permission_row_title)).setText(evaluation.item.title());
        ((TextView) row.findViewById(R.id.permission_row_description))
                .setText(evaluation.item.purpose());
        applyStatusPill((TextView) row.findViewById(R.id.permission_row_status), evaluation.state);
        return row;
    }

    /** Detailed row used by the Permission Manager section in Settings. */
    public static View managerRow(Context context, PermissionChecker.Evaluation evaluation,
            View.OnClickListener configureListener) {
        View row = LayoutInflater.from(context).inflate(R.layout.item_permission_manager_row, null);
        ImageView icon = row.findViewById(R.id.manager_row_icon);
        icon.setImageResource(evaluation.item.iconRes());
        UiIcons.tint(icon);
        ((TextView) row.findViewById(R.id.manager_row_title)).setText(evaluation.item.title());
        ((TextView) row.findViewById(R.id.manager_row_purpose))
                .setText(PermissionEvaluator.explanation(evaluation.item, evaluation.state));
        ((TextView) row.findViewById(R.id.manager_row_feature))
                .setText("Feature: " + evaluation.item.feature());
        ((TextView) row.findViewById(R.id.manager_row_last_checked))
                .setText(formatLastChecked(context, PermissionStore.lastCheckedMillis(context)));
        applyStatusPill((TextView) row.findViewById(R.id.manager_row_status), evaluation.state);

        TextView action = row.findViewById(R.id.manager_row_action);
        if (evaluation.item.isConfigurable()) {
            action.setText(evaluation.state.requiresSettingsAction() ? "Settings" : "Configure");
            action.setOnClickListener(configureListener);
            action.setContentDescription(action.getText() + " " + evaluation.item.title());
        } else {
            action.setText("System");
            action.setVisibility(View.INVISIBLE);
        }
        return row;
    }

    /** Launches the sequential permission workflow, optionally for a single target. */
    public static void start(Context context, @Nullable String targetId) {
        startWithOptions(context, targetId, targetId != null);
    }

    /** Launches the workflow with explicit control over optional steps. */
    public static void startWithOptions(Context context, @Nullable String targetId,
            boolean includeOptional) {
        Intent intent = new Intent(context, PermissionSetupActivity.class);
        if (targetId != null) intent.putExtra(PermissionSetupActivity.EXTRA_TARGET_ID, targetId);
        intent.putExtra(PermissionSetupActivity.EXTRA_INCLUDE_OPTIONAL, includeOptional);
        context.startActivity(intent);
    }

    /**
     * Non-blocking contextual warning shown when a feature is used with a denied
     * or revoked permission. Never blocks the app or the server.
     */
    public static void showFeatureWarning(Activity activity, String permissionId,
            @Nullable Runnable afterChoice) {
        PermissionItem item = PermissionInventory.find(permissionId);
        if (activity == null || activity.isFinishing() || item == null) {
            if (afterChoice != null) afterChoice.run();
            return;
        }
        PermissionChecker.Evaluation evaluation = PermissionChecker.evaluate(activity, item);
        if (evaluation.isGranted()) {
            if (afterChoice != null) afterChoice.run();
            return;
        }
        String title = evaluation.state == PermissionState.PERMANENTLY_DENIED
                ? item.title() + " requires Android Settings"
                : item.title() + " is not available";
        String message = PermissionEvaluator.explanation(item, evaluation.state)
                + "\n\nRelated feature: " + item.feature();
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(evaluation.state.requiresSettingsAction()
                        ? "Open Settings" : "Configure", (dialog, which) -> {
                    start(activity, item.id());
                    if (afterChoice != null) afterChoice.run();
                })
                .setNegativeButton("Continue anyway", (dialog, which) -> {
                    if (afterChoice != null) afterChoice.run();
                })
                .setCancelable(true)
                .show();
    }
}
