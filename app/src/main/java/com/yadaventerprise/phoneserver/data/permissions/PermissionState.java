package com.yadaventerprise.phoneserver.data.permissions;

import androidx.annotation.ColorRes;
import com.yadaventerprise.phoneserver.R;

/**
 * Display states for PhoneServer's permission onboarding and manager.
 *
 * <p>Optional permissions are never treated as mandatory: an unconfigured optional
 * permission is reported as {@link #OPTIONAL}, and an explicit denial keeps its
 * exact {@link #DENIED} / {@link #PERMANENTLY_DENIED} state with an explanatory
 * note that the feature can be skipped.</p>
 */
public enum PermissionState {
    GRANTED("Granted", R.color.online_green),
    NOT_GRANTED("Not granted", R.color.status_amber),
    DENIED("Denied", R.color.offline_red),
    PERMANENTLY_DENIED("Requires settings", R.color.offline_red),
    RESTRICTED_BY_ANDROID("Restricted by Android", R.color.status_amber),
    NOT_APPLICABLE("Not applicable", R.color.app_text_secondary),
    OPTIONAL("Optional", R.color.icon_mint);

    private final String label;
    @ColorRes private final int colorRes;

    PermissionState(String label, @ColorRes int colorRes) {
        this.label = label;
        this.colorRes = colorRes;
    }

    public String label() {
        return label;
    }

    @ColorRes
    public int colorRes() {
        return colorRes;
    }

    public boolean isGranted() {
        return this == GRANTED;
    }

    public boolean requiresSettingsAction() {
        return this == PERMANENTLY_DENIED || this == RESTRICTED_BY_ANDROID;
    }
}
