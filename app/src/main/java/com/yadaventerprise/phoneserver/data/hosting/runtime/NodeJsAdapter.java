package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Node.js adapter; requires a verified arm64 Android build (e.g. Termux node). */
public final class NodeJsAdapter extends AbstractRuntimeAdapter {

    public NodeJsAdapter() {
        super("nodejs", "Node.js", "node", "--version",
                Arrays.asList("/data/data/com.termux/files/usr/bin"),
                Arrays.asList("Express", "NestJS", "Next.js", "Nuxt", "React", "Vue",
                        "Angular", "Svelte", "Astro", "TypeScript", "Node.js"),
                "arm64-v8a native node binary; ~40 MB RAM; loopback port",
                "Install an Android arm64 Node.js package in a compatible environment and place "
                        + "the verified 'node' executable under files/runtimes/nodejs/bin/. "
                        + "npm/npm ci are intentionally not executed automatically.");
    }

    @Override
    public boolean canBuild() {
        return false; // no npm/package-manager execution on-device without approval/tooling
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (command.isEmpty()) return Collections.emptyList();
        // Only simple "npm run <script>" or "node <file>" forms; no shell interpolation.
        if (command.startsWith("npm run ")) {
            String script = command.substring("npm run ".length()).trim();
            if (!script.matches("[A-Za-z0-9_:-]{1,40}")) return Collections.emptyList();
            return Arrays.asList("npm", "run", script);
        }
        if (command.startsWith("node ")) {
            String script = command.substring("node ".length()).trim();
            if (!script.matches("[A-Za-z0-9._/-]{1,120}")) return Collections.emptyList();
            return Arrays.asList("node", script);
        }
        return Collections.emptyList();
    }
}
