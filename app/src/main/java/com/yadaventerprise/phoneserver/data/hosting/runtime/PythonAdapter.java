package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Python adapter; requires a verified arm64 Android Python executable. */
public final class PythonAdapter extends AbstractRuntimeAdapter {

    public PythonAdapter() {
        super("python", "Python", "python3", "--version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Arrays.asList("Django", "Flask", "FastAPI", "Python"),
                "arm64-v8a native python3 executable; ~30 MB RAM; loopback port",
                "Install an Android arm64 Python package and place the verified 'python3' "
                        + "executable under files/runtimes/python/bin/. pip is not run automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (command.startsWith("python ")) command = "python3 " + command.substring(7);
        if (!command.startsWith("python3 ")) return Collections.emptyList();
        String script = command.substring("python3 ".length()).trim();
        if (!script.matches("[A-Za-z0-9._: -]{1,120}")) return Collections.emptyList();
        List<String> out = new java.util.ArrayList<>();
        out.add("python3");
        out.addAll(Arrays.asList(script.split("\\s+")));
        return Collections.unmodifiableList(out);
    }
}
