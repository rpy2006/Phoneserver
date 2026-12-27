package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Go adapter; requires a verified arm64 Android Go toolchain/runtime. */
public final class GoAdapter extends AbstractRuntimeAdapter {

    public GoAdapter() {
        super("go", "Go", "go", "version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Collections.singletonList("Go"),
                "arm64-v8a native go toolchain or compiled binary; ~60 MB RAM; loopback port",
                "Provide a verified arm64 Go toolchain under files/runtimes/go/bin/go. "
                        + "Dependencies are not downloaded automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        return "go run .".equals(command) ? Arrays.asList("go", "run", ".") : Collections.emptyList();
    }
}
