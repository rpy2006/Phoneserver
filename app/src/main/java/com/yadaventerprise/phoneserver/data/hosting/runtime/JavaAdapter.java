package com.yadaventerprise.phoneserver.data.hosting.runtime;

import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Java/JVM adapter; Android's ART is not a desktop JVM, so a native JDK/JRE must be verified. */
public final class JavaAdapter extends AbstractRuntimeAdapter {

    public JavaAdapter() {
        super("java", "Java", "java", "-version",
                Collections.singletonList("/data/data/com.termux/files/usr/bin"),
                Arrays.asList("Spring Boot", "Java"),
                "arm64-v8a native JVM; ~120 MB RAM; loopback port",
                "Android does not ship a desktop JVM. Provide a verified arm64 Java runtime "
                        + "under files/runtimes/java/bin/java and a prebuilt jar; Maven/Gradle "
                        + "builds are not executed automatically.");
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        String command = resolvedStartCommand(config);
        if (!command.startsWith("java -jar ")) return Collections.emptyList();
        String jar = command.substring("java -jar ".length()).trim();
        if (!jar.matches("[A-Za-z0-9._/-]{1,120}")) return Collections.emptyList();
        return Arrays.asList("java", "-jar", jar);
    }
}
