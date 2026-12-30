package com.yadaventerprise.phoneserver.ui.permissions;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.NestedScrollView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.permissions.PermissionState;
import com.yadaventerprise.phoneserver.data.permissions.PermissionStore;

/**
 * First-launch permission explanation popup. Shown once while setup is incomplete,
 * never re-shown after the user chooses Configure Permissions or Later.
 */
public final class PermissionOnboardingDialog {

    private PermissionOnboardingDialog() {
    }

    /** Returns true if the popup was shown on this launch. */
    public static boolean showIfNeeded(AppCompatActivity activity) {
        if (activity == null || activity.isFinishing()
                || PermissionStore.isOnboardingSeen(activity)) {
            return false;
        }
        PermissionStore.markOnboardingSeen(activity);
        PermissionChecker.recheck(activity);

        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_permission_setup, null);
        LinearLayout rows = view.findViewById(R.id.permission_dialog_rows);
        for (PermissionChecker.Evaluation evaluation : PermissionChecker.evaluateAll(activity)) {
            if (evaluation.state == PermissionState.NOT_APPLICABLE) continue;
            rows.addView(PermissionUi.compactRow(activity, evaluation));
        }
        TextView note = new TextView(activity);
        note.setText("Android may restrict notifications or background server activity during "
                + "Doze. Settings → Permission Manager lets you review every permission, "
                + "including optional ones. " + PermissionInventory.NOT_REQUESTED_NOTE);
        note.setTextColor(activity.getResources().getColor(R.color.app_text_secondary));
        note.setTextAppearance(R.style.TextAppearance_PhoneServer_BodyDescription);
        note.setTextSize(12f);
        note.setPadding(0, 12, 0, 4);
        rows.addView(note);

        NestedScrollView scroll = view.findViewById(R.id.permission_dialog_scroll);
        int maxHeight = (int) Math.min(
                activity.getResources().getDimension(R.dimen.permission_dialog_max_height),
                screenHeight(activity) * 0.45f);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxHeight));

        AlertDialog dialog = new AlertDialog.Builder(activity,
                R.style.Theme_PhoneServer_PermissionDialog)
                .setView(view)
                .setCancelable(false)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        view.findViewById(R.id.permission_dialog_later).setOnClickListener(v -> {
            PermissionStore.markOnboardingCompleted(activity);
            dialog.dismiss();
        });
        view.findViewById(R.id.permission_dialog_configure).setOnClickListener(v -> {
            PermissionStore.markOnboardingCompleted(activity);
            dialog.dismiss();
            PermissionUi.start(activity, null);
        });
        dialog.show();
        return true;
    }

    private static int screenHeight(Context context) {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return metrics.heightPixels;
    }
}
