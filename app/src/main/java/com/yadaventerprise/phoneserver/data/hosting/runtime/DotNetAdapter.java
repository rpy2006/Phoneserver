package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** .NET adapter; requires a verified arm64 Android dotnet host. */
public final class DotNetAdapter extends AbstractRuntimeAdapter {

    public DotNetAdapter() {
        super("dotnet", ".NET", "dotnet", "--version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Collections.singletonList(".NET"),
                "arm64-v8a native dotnet host; ~100 MB RAM; loopback port",
                "Provide a verified arm64 .NET runtime under files/runtimes/dotnet/bin/dotnet. "
                        + "NuGet restore and dotnet build are not run automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (!command.startsWith("dotnet run --urls ")) return Collections.emptyList();
        String url = command.substring("dotnet run --urls ".length()).trim();
        if (!url.matches("http://127\\.0\\.0\\.1:\\d{1,5}")) return Collections.emptyList();
        return Arrays.asList("dotnet", "run", "--urls", url);
    }
}
