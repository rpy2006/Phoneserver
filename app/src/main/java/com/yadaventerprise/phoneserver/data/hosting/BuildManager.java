package com.yadaventerprise.phoneserver.data.hosting;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeAdapter;
import com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeManager;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Approval-gated build step for non-static projects.
 *
 * <p>No command from an imported repository is ever executed without explicit user approval,
 * an available Android-compatible runtime with build capability, and an allow-listed argv.
 */
public final class BuildManager {

    private final ProcessManager processes;
    private final DeploymentLogger logger;

    public BuildManager(ProcessManager processes, DeploymentLogger logger) {
        this.processes = processes;
        this.logger = logger;
    }

    /** Returns an empty list when a build is not required (static projects). */
    public static List<String> allowedArgv(String buildCommand) {
        if (buildCommand == null || buildCommand.trim().isEmpty()) return Collections.emptyList();
        String cmd = buildCommand.trim().toLowerCase(Locale.US);
        if (cmd.equals("npm run build")) return Arrays.asList("npm", "run", "build");
        if (cmd.equals("npm ci")) return Arrays.asList("npm", "ci");
        if (cmd.equals("npm ci && npm run build")) {
            return Arrays.asList("npm", "ci", "--ignore-scripts");
        }
        if (cmd.equals("python3 -m compileall .")) {
            return Arrays.asList("python3", "-m", "compileall", ".");
        }
        if (cmd.equals("go build .")) return Arrays.asList("go", "build", ".");
        if (cmd.equals("cargo build --release")) return Arrays.asList("cargo", "build", "--release");
        return Collections.emptyList();
    }

    /** Builds when needed; returns null if cancelled and an error string on failure. */
    public String build(Context context, DeploymentConfig config, File workDir,
                        Collection<String> secrets, BooleanSupplier cancelCheck) {
        if (config == null || workDir == null || !workDir.isDirectory()) {
            return "Deployment source directory is missing";
        }
        if (!"FRONTEND_BUILD".equals(config.projectKind) && buildCommandRequired(config)) {
            return "Unsupported build step for project kind " + config.projectKind;
        }
        List<String> argv = allowedArgv(config.buildCommand);
        if (argv.isEmpty()) return "No build is needed for this project";
        if (!config.approved) {
            return "Deployment approval is required before running any build command";
        }
        String runtimeError = RuntimeManager.checkUsable(context, config);
        if (!runtimeError.isEmpty()) return runtimeError;
        RuntimeAdapter adapter = RuntimeManager.forDeployment(context, config);
        if (adapter == null || !adapter.canBuild()) {
            return "Runtime '" + (adapter == null ? config.runtime : adapter.name())
                    + "' cannot run build commands on this Android device; "
                    + "provide a prebuilt static dist/ instead";
        }
        if (cancelCheck != null && cancelCheck.getAsBoolean()) return "CANCELLED";
        logger.info(config.id, "Build command (approved): " + ProcessManager.describeArgv(argv), secrets);
        ProcessManager.Result result = processes.run(config.id, workDir, argv,
                Collections.emptyMap(), ProcessManager.DEFAULT_TIMEOUT_MS, secrets);
        if (result.cancelled) return "CANCELLED";
        if (result.timedOut) return "Build timed out after 120 seconds";
        if (!result.ok()) return "Build failed with exit code " + result.exitCode;
        return null;
    }

    private static boolean buildCommandRequired(DeploymentConfig config) {
        return config.buildCommand != null && !config.buildCommand.trim().isEmpty();
    }
}
