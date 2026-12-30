package com.yadaventerprise.phoneserver.data.permissions;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import com.yadaventerprise.phoneserver.R;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** One audited Android permission or special setting required by a real feature. */
public final class PermissionItem {

    public enum Requirement {
        /** Server cannot operate correctly without this capability. */
        REQUIRED,
        /** Only needed when the user uses the corresponding optional feature. */
        OPTIONAL,
        /** Declared in the manifest and granted by the system at install time. */
        SYSTEM
    }

    public enum Kind {
        /** Runtime dangerous permission requested through Activity Result APIs. */
        RUNTIME,
        /** Special app access changed by the user in Android Settings. */
        SPECIAL_SETTINGS,
        /** Install-time permission; no runtime user grant exists. */
        INSTALL_TIME
    }

    private final String id;
    private final String title;
    private final String purpose;
    private final String feature;
    private final String consequence;
    private final Requirement requirement;
    private final Kind kind;
    private final List<String> runtimePermissions;
    private final int iconRes;
    private final int minSdk;
    private final int maxSdk;

    private PermissionItem(Builder builder) {
        this.id = builder.id;
        this.title = builder.title;
        this.purpose = builder.purpose;
        this.feature = builder.feature;
        this.consequence = builder.consequence;
        this.requirement = builder.requirement;
        this.kind = builder.kind;
        this.runtimePermissions = Collections.unmodifiableList(
                Arrays.asList(builder.runtimePermissions));
        this.iconRes = builder.iconRes;
        this.minSdk = builder.minSdk;
        this.maxSdk = builder.maxSdk;
    }

    public String id() { return id; }
    public String title() { return title; }
    public String purpose() { return purpose; }
    public String feature() { return feature; }
    public String consequence() { return consequence; }
    public Requirement requirement() { return requirement; }
    public Kind kind() { return kind; }
    public List<String> runtimePermissions() { return runtimePermissions; }
    @DrawableRes public int iconRes() { return iconRes; }
    public int minSdk() { return minSdk; }
    public int maxSdk() { return maxSdk; }

    public boolean appliesToSdk(int sdk) {
        return sdk >= minSdk && sdk <= maxSdk;
    }

    public boolean isConfigurable() {
        return kind == Kind.RUNTIME || kind == Kind.SPECIAL_SETTINGS;
    }

    public String permissionSummary() {
        if (runtimePermissions.isEmpty()) return "System settings";
        StringBuilder out = new StringBuilder();
        for (String permission : runtimePermissions) {
            if (out.length() > 0) out.append(", ");
            String simple = permission.substring(permission.lastIndexOf('.') + 1);
            out.append(simple);
        }
        return out.toString();
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public static final class Builder {
        private final String id;
        private String title = "";
        private String purpose = "";
        private String feature = "";
        private String consequence = "";
        private Requirement requirement = Requirement.OPTIONAL;
        private Kind kind = Kind.RUNTIME;
        private String[] runtimePermissions = new String[0];
        private int iconRes = R.drawable.ic_shield;
        private int minSdk = 0;
        private int maxSdk = Integer.MAX_VALUE;

        private Builder(String id) { this.id = id; }

        public Builder title(String v) { this.title = v; return this; }
        public Builder purpose(String v) { this.purpose = v; return this; }
        public Builder feature(String v) { this.feature = v; return this; }
        public Builder consequence(String v) { this.consequence = v; return this; }
        public Builder requirement(Requirement v) { this.requirement = v; return this; }
        public Builder kind(Kind v) { this.kind = v; return this; }
        public Builder runtimePermissions(String... v) { this.runtimePermissions = v; return this; }
        public Builder iconRes(@DrawableRes int v) { this.iconRes = v; return this; }
        public Builder minSdk(int v) { this.minSdk = v; return this; }
        public Builder maxSdk(int v) { this.maxSdk = v; return this; }
        public PermissionItem build() {
            if (title.isEmpty() || feature.isEmpty()) {
                throw new IllegalStateException("PermissionItem needs title and feature: " + id);
            }
            return new PermissionItem(this);
        }
    }

    @NonNull
    @Override
    public String toString() {
        return "PermissionItem{" + id + ", " + kind + ", " + requirement + "}";
    }
}
