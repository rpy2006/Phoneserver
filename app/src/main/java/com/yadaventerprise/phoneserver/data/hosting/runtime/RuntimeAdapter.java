package com.yadaventerprise.phoneserver.data.hosting.runtime;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import java.util.List;

/** Contract for a deployment runtime; availability is verified, never assumed. */
public interface RuntimeAdapter {

    String id();

    String name();

    /** Detected version string, or empty when unavailable. */
    String version(Context context);

    /** Android ABI compatibility statement, e.g. "arm64-v8a (native executable required)". */
    String abiCompatibility();

    boolean isAvailable(Context context);

    /** Human-readable status: AVAILABLE or UNAVAILABLE with the concrete reason. */
    String availabilityStatus(Context context);

    /** Android PhoneServer never runs untrusted package managers or install scripts. */
    boolean canInstallDependencies();

    boolean canBuild();

    /** Argv for starting the deployed app (no shell interpolation). */
    List<String> startCommand(DeploymentConfig config);

    /** Declared stop argv for external supervision; PhoneServer stops its own child via Process.destroy(). */
    List<String> stopCommand(DeploymentConfig config);

    /** Verifies the deployed app answers on the loopback internal port. */
    boolean healthCheck(int internalPort, long timeoutMs);

    List<String> supportedProjectTypes();

    String resourceRequirements();

    /** Installation requirements for users who provide an Android-compatible runtime. */
    String installationNote();
}
