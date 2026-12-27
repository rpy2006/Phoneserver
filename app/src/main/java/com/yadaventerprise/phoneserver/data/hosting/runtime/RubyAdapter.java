package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Collections;
import java.util.List;

/** Ruby / Rails adapter; requires a verified arm64 Android Ruby executable. */
public final class RubyAdapter extends AbstractRuntimeAdapter {

    public RubyAdapter() {
        super("ruby", "Ruby", "ruby", "--version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Collections.singletonList("Ruby on Rails"),
                "arm64-v8a native ruby executable; ~40 MB RAM; loopback port",
                "Install an Android arm64 Ruby package and place the verified 'ruby' "
                        + "executable under files/runtimes/ruby/bin/. Bundler is not run automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (!command.startsWith("rails server")) return Collections.emptyList();
        String[] parts = command.split("\\s+");
        for (String part : parts) {
            if (!part.matches("[A-Za-z0-9._:=/-]{1,60}")) return Collections.emptyList();
        }
        List<String> out = new java.util.ArrayList<>();
        out.add("ruby");
        out.add("bin/rails");
        for (int i = 2; i < parts.length; i++) out.add(parts[i]);
        return Collections.unmodifiableList(out);
    }
}
