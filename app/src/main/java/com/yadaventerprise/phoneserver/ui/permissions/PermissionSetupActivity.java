package com.yadaventerprise.phoneserver.ui.permissions;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionEvaluator;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem;
import com.yadaventerprise.phoneserver.data.permissions.PermissionSettingsIntents;
import com.yadaventerprise.phoneserver.data.permissions.PermissionState;
import com.yadaventerprise.phoneserver.data.permissions.PermissionStore;
import com.yadaventerprise.phoneserver.data.permissions.PermissionWorkflow;
import com.yadaventerprise.phoneserver.service.BatteryOptimizationHelper;

/**
 * Sequential, version-aware permission configuration wizard.
 *
 * <p>Each step explains one permission or special setting, requests a single
 * runtime permission via the Activity Result API or hands off to Android Settings,
 * then rechecks live state on return. Optional permissions never block progress.</p>
 */
public class PermissionSetupActivity extends AppCompatActivity {

    public static final String EXTRA_TARGET_ID = "extra_permission_target_id";
    public static final String EXTRA_INCLUDE_OPTIONAL = "extra_permission_include_optional";

    private enum Mode { EXPLAIN, DENIED, SUMMARY }

    private PermissionWorkflow workflow;
    private Mode mode = Mode.EXPLAIN;
    private PermissionItem activeItem;
    private PermissionState activeState;
    private boolean awaitingSettingsReturn;
    private boolean fromOnboarding;
    private String pendingRuntimePermission;

    private final ActivityResultLauncher<String> runtimeLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> onRuntimeResult(granted));
    private final ActivityResultLauncher<Intent> settingsLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> onSettingsReturn());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_permission_setup);

        String targetId = getIntent().getStringExtra(EXTRA_TARGET_ID);
        boolean includeOptional = getIntent().getBooleanExtra(EXTRA_INCLUDE_OPTIONAL, false);
        fromOnboarding = !includeOptional && targetId == null;
        workflow = PermissionWorkflow.create(android.os.Build.VERSION.SDK_INT, targetId, includeOptional);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        PermissionChecker.recheck(this);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PermissionChecker.recheck(this);
        if (awaitingSettingsReturn) {
            awaitingSettingsReturn = false;
            onSettingsReturn();
        } else if (mode == Mode.EXPLAIN && activeItem != null && activeItem.isConfigurable()) {
            PermissionChecker.Evaluation evaluation = PermissionChecker.evaluate(this, activeItem);
            if (evaluation.state != activeState) {
                activeState = evaluation.state;
                render();
            }
        }
    }

    private void onSettingsReturn() {
        PermissionItem item = workflow.current();
        if (item == null) {
            renderSummary();
            return;
        }
        PermissionChecker.Evaluation evaluation = PermissionChecker.evaluate(this, item);
        activeItem = item;
        activeState = evaluation.state;
        if (evaluation.isGranted()) {
            workflow.record(evaluation.state);
            advance();
            return;
        }
        if (evaluation.state.requiresSettingsAction()) {
            mode = Mode.DENIED;
        } else {
            mode = Mode.EXPLAIN;
        }
        render();
    }

    private void onRuntimeResult(boolean granted) {
        PermissionItem item = activeItem;
        String permission = pendingRuntimePermission;
        pendingRuntimePermission = null;
        if (item == null) {
            renderSummary();
            return;
        }
        PermissionStore.markRequested(this, item.id());
        PermissionChecker.Evaluation evaluation = PermissionChecker.evaluate(this, item);
        activeState = evaluation.state;
        if (granted) {
            if (firstUngrantedPermission(item) == null) {
                workflow.record(evaluation.state);
                advance();
            } else {
                requestNextRuntimePermission(item);
            }
            return;
        }
        if (permission != null && PermissionChecker.showRationale(this, item)
                && permission.equals(firstUngrantedPermission(item))) {
            activeState = PermissionState.DENIED;
            mode = Mode.EXPLAIN;
            render();
            return;
        }
        mode = Mode.DENIED;
        render();
    }

    @Nullable
    private String firstUngrantedPermission(PermissionItem item) {
        for (String permission : item.runtimePermissions()) {
            if (!ContextCompatCheck.granted(this, permission)) return permission;
        }
        return null;
    }

    private void advance() {
        PermissionItem next = workflow.current();
        if (next == null) {
            renderSummary();
            return;
        }
        activeItem = next;
        activeState = PermissionChecker.evaluate(this, next).state;
        mode = Mode.EXPLAIN;
        render();
    }

    private void render() {
        ((TextView) findViewById(R.id.permission_setup_progress))
                .setText(workflow.progressLabel());
        LinearLayout content = findViewById(R.id.permission_setup_content);
        content.removeAllViews();
        TextView primary = findViewById(R.id.permission_setup_primary);
        TextView secondary = findViewById(R.id.permission_setup_secondary);
        primary.setVisibility(View.VISIBLE);
        secondary.setVisibility(View.VISIBLE);

        if (mode == Mode.SUMMARY || workflow.isComplete()) {
            renderSummary();
            return;
        }

        PermissionItem item = workflow.current();
        if (item == null) {
            renderSummary();
            return;
        }
        activeItem = item;
        activeState = PermissionChecker.evaluate(this, item).state;

        content.addView(sectionTitle(item.title(), item.iconRes()));
        content.addView(statusRow(activeState));
        content.addView(bodyText(PermissionEvaluator.explanation(item, activeState)));
        content.addView(bodyText("Related feature: " + item.feature()));
        if (mode == Mode.DENIED) {
            content.addView(bodyText("Affected feature: " + item.consequence()));
        }
        if (!item.runtimePermissions().isEmpty()) {
            content.addView(bodyText("Android permission: " + item.permissionSummary()));
        }
        if (PermissionInventory.ID_BATTERY.equals(item.id())) {
            content.addView(bodyText(BatteryOptimizationHelper.guidanceForDevice()));
        }
        if (item.requirement() == PermissionItem.Requirement.OPTIONAL) {
            content.addView(bodyText("Optional — you can skip this and keep using PhoneServer. "
                    + "Change it later in Settings → Permission Manager."));
        }
        if (activeState.requiresSettingsAction()) {
            content.addView(bodyText("Android won't show another popup. Open the system screen "
                    + "below to change this yourself."));
        }

        secondary.setText(workflow.position() > 0 ? "Back" : "Skip");
        secondary.setOnClickListener(v -> {
            if (workflow.position() > 0) {
                stepBack();
            } else {
                finish();
            }
        });

        if (activeState.requiresSettingsAction()) {
            primary.setText("Open Settings");
            primary.setOnClickListener(v -> openSettingsFor(item));
        } else if (mode == Mode.DENIED) {
            primary.setText("Continue without it");
            primary.setOnClickListener(v -> {
                workflow.record(activeState);
                advance();
            });
        } else if (item.kind() == PermissionItem.Kind.SPECIAL_SETTINGS) {
            primary.setText("Open Settings");
            primary.setOnClickListener(v -> openSettingsFor(item));
        } else {
            primary.setText("Continue");
            primary.setOnClickListener(v -> requestNextRuntimePermission(item));
        }
    }

    private void stepBack() {
        if (workflow.position() <= 0) return;
        // Rebuild the workflow up to the previous step so back does not duplicate outcomes.
        PermissionWorkflow rebuilt = PermissionWorkflow.create(android.os.Build.VERSION.SDK_INT,
                getIntent().getStringExtra(EXTRA_TARGET_ID),
                getIntent().getBooleanExtra(EXTRA_INCLUDE_OPTIONAL, false));
        for (int i = 0; i < workflow.position() - 1; i++) {
            PermissionItem done = workflow.steps().get(i);
            rebuilt.record(workflow.outcomes().containsKey(done.id())
                    ? workflow.outcomes().get(done.id())
                    : PermissionChecker.evaluate(this, done).state);
        }
        workflow = rebuilt;
        mode = Mode.EXPLAIN;
        advance();
    }

    private void requestNextRuntimePermission(PermissionItem item) {
        String next = firstUngrantedPermission(item);
        if (next == null) {
            PermissionStore.markRequested(this, item.id());
            workflow.record(PermissionChecker.evaluate(this, item).state);
            advance();
            return;
        }
        pendingRuntimePermission = next;
        try {
            runtimeLauncher.launch(next);
        } catch (RuntimeException e) {
            pendingRuntimePermission = null;
            mode = Mode.DENIED;
            render();
        }
    }

    private void openSettingsFor(PermissionItem item) {
        PermissionStore.markRequested(this, item.id());
        Intent intent = PermissionSettingsIntents.forItem(this, item.id());
        try {
            awaitingSettingsReturn = true;
            settingsLauncher.launch(intent);
        } catch (RuntimeException e) {
            awaitingSettingsReturn = false;
            mode = Mode.DENIED;
            render();
        }
    }

    private void renderSummary() {
        mode = Mode.SUMMARY;
        PermissionChecker.recheck(this);
        ((TextView) findViewById(R.id.permission_setup_progress))
                .setText("Setup complete");
        LinearLayout content = findViewById(R.id.permission_setup_content);
        content.removeAllViews();

        content.addView(sectionTitle("Permission summary", R.drawable.ic_shield));
        boolean hasEssentialDenial = false;
        for (PermissionChecker.Evaluation evaluation : PermissionChecker.evaluateAll(this)) {
            content.addView(PermissionUi.compactRow(this, evaluation));
            if (PermissionEvaluator.isEssentialAndUnavailable(evaluation.item, evaluation.state)) {
                hasEssentialDenial = true;
            }
        }

        if (hasEssentialDenial) {
            content.addView(bodyText("Some essential permissions were not granted. The affected "
                    + "features may not work until you enable them in Android Settings. "
                    + "PhoneServer will stay open and usable."));
        } else {
            content.addView(bodyText("Essential permissions are configured. You can enable "
                    + "optional features any time from Settings → Permission Manager."));
        }
        content.addView(bodyText("Notification & battery restrictions: Android may limit "
                + "background notifications or stop the server during Doze even with permissions "
                + "granted. Use the buttons below to review those system settings yourself."));
        content.addView(bodyText(PermissionInventory.NOT_REQUESTED_NOTE));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, 12, 0, 4);
        TextView batteryButton = settingsButton("Battery Settings",
                v -> openDirectSettings(PermissionInventory.ID_BATTERY));
        TextView notificationButton = settingsButton("Notification Settings",
                v -> openDirectSettings(PermissionInventory.ID_NOTIFICATIONS));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, (int) getResources().getDimension(R.dimen.touch_target_standard), 1f);
        batteryButton.setLayoutParams(params);
        notificationButton.setLayoutParams(new LinearLayout.LayoutParams(
                0, (int) getResources().getDimension(R.dimen.touch_target_standard), 1f));
        ((LinearLayout.LayoutParams) notificationButton.getLayoutParams()).leftMargin =
                (int) getResources().getDimension(R.dimen.permission_dialog_padding) / 2;
        buttons.addView(batteryButton);
        buttons.addView(notificationButton);
        content.addView(buttons);

        TextView primary = findViewById(R.id.permission_setup_primary);
        TextView secondary = findViewById(R.id.permission_setup_secondary);
        secondary.setVisibility(View.GONE);
        primary.setText("Done");
        primary.setOnClickListener(v -> {
            PermissionStore.markOnboardingCompleted(this);
            PermissionChecker.recheck(this);
            finish();
        });
    }

    private void openDirectSettings(String id) {
        try {
            settingsLauncher.launch(PermissionSettingsIntents.forItem(this, id));
        } catch (RuntimeException ignored) {
            // System settings unavailable on this device; no crash.
        }
    }

    private View sectionTitle(String text, int iconRes) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, 8, 0, 8);
        TextView icon = new TextView(this);
        icon.setText("●");
        icon.setTextColor(ContextCompat.getColor(this, R.color.icon_mint));
        icon.setTextSize(18f);
        row.addView(icon);
        TextView title = new TextView(this);
        title.setText(text);
        title.setTextColor(ContextCompat.getColor(this, R.color.app_text_primary));
        title.setTextAppearance(R.style.TextAppearance_PhoneServer_SectionHeading);
        title.setPadding((int) getResources().getDimension(R.dimen.permission_dialog_padding) / 4, 0, 0, 0);
        row.addView(title);
        return row;
    }

    private View statusRow(PermissionState state) {
        TextView pill = new TextView(this);
        pill.setPadding((int) getResources().getDimension(R.dimen.permission_dialog_padding) / 2,
                12, (int) getResources().getDimension(R.dimen.permission_dialog_padding) / 2, 12);
        PermissionUi.applyStatusPill(pill, state);
        return pill;
    }

    private View bodyText(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(ContextCompat.getColor(this, R.color.app_text_secondary));
        view.setTextAppearance(R.style.TextAppearance_PhoneServer_BodyDescription);
        int pad = (int) getResources().getDimension(R.dimen.permission_dialog_padding) / 2;
        view.setPadding(0, 8, 0, 8);
        return view;
    }

    private TextView settingsButton(String label, View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setGravity(android.view.Gravity.CENTER);
        button.setTextColor(ContextCompat.getColor(this, R.color.icon_mint));
        button.setTextAppearance(R.style.TextAppearance_PhoneServer_NavigationLabel);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(getResources().getDimension(R.dimen.icon_corner_radius));
        bg.setColor(ContextCompat.getColor(this, R.color.icon_container));
        button.setBackground(bg);
        button.setOnClickListener(listener);
        return button;
    }

    @Override
    public void onBackPressed() {
        // Completing without granting does not block the app; mark onboarding completed.
        if (fromOnboarding) PermissionStore.markOnboardingCompleted(this);
        super.onBackPressed();
    }

    /** Thin wrapper kept separate so the class can be read without static ContextCompat imports. */
    private static final class ContextCompatCheck {
        private static boolean granted(android.content.Context context, String permission) {
            return androidx.core.content.ContextCompat.checkSelfPermission(context, permission)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
    }
}
