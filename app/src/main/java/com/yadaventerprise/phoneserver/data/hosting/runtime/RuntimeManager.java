package com.yadaventerprise.phoneserver.data.hosting.runtime;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;

/** Resolves and verifies runtime availability before any build or start is attempted. */
public final class RuntimeManager {

    private RuntimeManager() {
    }

    public static RuntimeAdapter forDeployment(Context context, DeploymentConfig config) {
        if (config == null) return null;
        String id = config.runtime == null || config.runtime.trim().isEmpty()
                ? "static" : config.runtime.trim().toLowerCase(java.util.Locale.US);
        return RuntimeRegistry.get(id);
    }

    /** Returns a human-readable refusal reason, or empty when the runtime may be used. */
    public static String checkUsable(Context context, DeploymentConfig config) {
        RuntimeAdapter adapter = forDeployment(context, config);
        if (adapter == null) return "Unknown runtime: " + safeRuntime(config);
        if (!adapter.isAvailable(context)) {
            return "Runtime '" + adapter.name() + "' is not available on this Android device: "
                    + adapter.availabilityStatus(context)
                    + ". No runtime is downloaded or installed automatically.";
        }
        if (adapter.startCommand(config).isEmpty() && !"static".equals(adapter.id())) {
            return "Start command is not supported or not allow-listed for " + adapter.name();
        }
        return "";
    }

    private static String safeRuntime(DeploymentConfig config) {
        String value = config == null ? "" : config.runtime;
        return value == null ? "" : value.replaceAll("[^A-Za-z0-9._-]", "");
    }
}
