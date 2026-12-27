package com.yadaventerprise.phoneserver.data.hosting.runtime;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.Collections;
import java.util.List;

/** In-process static serving through the existing SimpleHttpServer/WebsiteHostingStore. */
public final class StaticSiteAdapter implements RuntimeAdapter {

    @Override
    public String id() {
        return "static";
    }

    @Override
    public String name() {
        return "Static Hosting (built-in)";
    }

    @Override
    public String version(Context context) {
        return "1.0";
    }

    @Override
    public String abiCompatibility() {
        return "Pure Java/Android; no external binary or ABI restriction";
    }

    @Override
    public boolean isAvailable(Context context) {
        return true;
    }

    @Override
    public String availabilityStatus(Context context) {
        return "AVAILABLE: built into PhoneServer";
    }

    @Override
    public boolean canInstallDependencies() {
        return false;
    }

    @Override
    public boolean canBuild() {
        return false;
    }

    @Override
    public List<String> startCommand(DeploymentConfig config) {
        return Collections.emptyList(); // served by WebsiteHostingStore
    }

    @Override
    public List<String> stopCommand(DeploymentConfig config) {
        return Collections.emptyList();
    }

    @Override
    public boolean healthCheck(int internalPort, long timeoutMs) {
        return true; // no external process
    }

    @Override
    public List<String> supportedProjectTypes() {
        return Collections.singletonList("Static HTML/CSS/JS");
    }

    @Override
    public String resourceRequirements() {
        return "In-process; served from /sites/{slug}/";
    }

    @Override
    public String installationNote() {
        return "No installation required. Enable Website Hosting and use a static project.";
    }
}
