package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** PHP adapter; requires a verified arm64 Android php CLI executable. */
public final class PhpAdapter extends AbstractRuntimeAdapter {

    public PhpAdapter() {
        super("php", "PHP", "php", "--version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Arrays.asList("Laravel", "Symfony", "WordPress", "PHP"),
                "arm64-v8a native php CLI; ~25 MB RAM; loopback port",
                "Install an Android arm64 PHP CLI and place the verified 'php' executable "
                        + "under files/runtimes/php/bin/. Composer is not run automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (!command.startsWith("php ")) return Collections.emptyList();
        String[] parts = command.split("\\s+");
        List<String> out = new java.util.ArrayList<>();
        out.add("php");
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].matches("[A-Za-z0-9._:=/-]{1,80}")) return Collections.emptyList();
            out.add(parts[i]);
        }
        return Collections.unmodifiableList(out);
    }
}
