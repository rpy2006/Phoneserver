package com.yadaventerprise.phoneserver.data.permissions;

import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Requirement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JVM sequential workflow for the permission setup wizard.
 *
 * <p>Steps are visited one at a time: check state, explain, request (runtime)
 * or hand off to Settings (special access), recheck, record outcome, advance.
 * Optional permissions are skipped during first-launch onboarding unless the
 * user explicitly chose them from Settings or a contextual feature warning.</p>
 */
public final class PermissionWorkflow {

    private final List<PermissionItem> steps;
    private final Map<String, PermissionState> outcomes = new LinkedHashMap<>();
    private int index;

    private PermissionWorkflow(List<PermissionItem> steps) {
        this.steps = Collections.unmodifiableList(steps);
    }

    /** Ordered step list for a given Android SDK. */
    public static List<PermissionItem> stepsFor(int sdk, String targetId, boolean includeOptional) {
        List<PermissionItem> steps = new ArrayList<>();
        PermissionItem target = targetId == null ? null : PermissionInventory.findForSdk(targetId, sdk);
        for (PermissionItem item : PermissionInventory.configurableItems(sdk)) {
            if (item.id().equals(targetId)) continue;
            if (includeOptional || item.requirement() == Requirement.REQUIRED) {
                steps.add(item);
            }
        }
        if (target != null && !steps.contains(target)) {
            steps.add(0, target);
        }
        return Collections.unmodifiableList(steps);
    }

    public static PermissionWorkflow create(int sdk, String targetId, boolean includeOptional) {
        return new PermissionWorkflow(stepsFor(sdk, targetId, includeOptional));
    }

    public PermissionItem current() {
        return index < steps.size() ? steps.get(index) : null;
    }

    public int position() {
        return index;
    }

    public int total() {
        return steps.size();
    }

    public boolean isComplete() {
        return index >= steps.size();
    }

    public List<PermissionItem> steps() {
        return steps;
    }

    public Map<String, PermissionState> outcomes() {
        return Collections.unmodifiableMap(outcomes);
    }

    /** Records the rechecked state of the current step and advances to the next. */
    public void record(PermissionState state) {
        PermissionItem item = current();
        if (item == null) return;
        outcomes.put(item.id(), state);
        index++;
    }

    /** True if a required permission remains unavailable after the workflow. */
    public boolean hasEssentialDenial() {
        for (Map.Entry<String, PermissionState> entry : outcomes.entrySet()) {
            PermissionItem item = PermissionInventory.find(entry.getKey());
            if (item != null && PermissionEvaluator.isEssentialAndUnavailable(item, entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** Single-line progress indicator shown in the setup toolbar. */
    public String progressLabel() {
        if (steps.isEmpty()) return "No runtime permissions needed on this Android version";
        if (isComplete()) return "Setup complete";
        return String.format(java.util.Locale.US, "Step %d of %d · %s",
                index + 1, steps.size(), current().title());
    }
}
