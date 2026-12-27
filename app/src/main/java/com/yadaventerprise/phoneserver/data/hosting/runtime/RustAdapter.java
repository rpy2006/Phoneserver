package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Rust adapter; requires a verified arm64 Android cargo/rustc toolchain. */
public final class RustAdapter extends AbstractRuntimeAdapter {

    public RustAdapter() {
        super("rust", "Rust", "cargo", "--version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Collections.singletonList("Rust"),
                "arm64-v8a native Rust toolchain or prebuilt binary; ~80 MB RAM; loopback port",
                "Provide a verified arm64 Rust toolchain under files/runtimes/rust/bin/cargo. "
                        + "Crate downloads and builds are not run automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        return "cargo run".equals(command) ? Arrays.asList("cargo", "run")
                : Collections.emptyList();
    }
}
