package com.yadaventerprise.phoneserver.data.hosting.runtime;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStorage;
import com.yadaventerprise.phoneserver.data.hosting.SecretRedactor;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Base for external Android-compatible runtimes.
 *
 * <p>A runtime is reported AVAILABLE only when a verified arm64 ELF executable is present in an
 * app-private runtime path or an explicitly listed Android-compatible directory and answers a
 * bounded --version probe.
 * Nothing is downloaded or installed automatically.
 */
public abstract class AbstractRuntimeAdapter implements RuntimeAdapter {

    protected final String id;
    protected final String name;
    protected final String binaryName;
    protected final String versionFlag;
    private final List<String> extraPaths;
    private final List<String> projectTypes;
    private final String requirements;
    private final String installNote;

    protected AbstractRuntimeAdapter(String id, String name, String binaryName, String versionFlag,
                                     List<String> extraPaths, List<String> projectTypes,
                                     String requirements, String installNote) {
        this.id = id;
        this.name = name;
        this.binaryName = binaryName;
        this.versionFlag = versionFlag;
        this.extraPaths = extraPaths == null ? Collections.emptyList() : extraPaths;
        this.projectTypes = projectTypes == null ? Collections.emptyList() : projectTypes;
        this.requirements = requirements;
        this.installNote = installNote;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String abiCompatibility() {
        return "arm64-v8a native ELF executable only; no desktop Linux or x86 binaries";
    }

    @Override
    public boolean canInstallDependencies() {
        return false;
    }

    @Override
    public boolean canBuild() {
        return isAvailableBinary(findExecutable(null));
    }

    @Override
    public List<String> stopCommand(DeploymentConfig config) {
        return Collections.unmodifiableList(Arrays.asList("kill", "-TERM", "<deployment-pid>"));
    }

    @Override
    public List<String> supportedProjectTypes() {
        return Collections.unmodifiableList(projectTypes);
    }

    @Override
    public String resourceRequirements() {
        return requirements;
    }

    @Override
    public String installationNote() {
        return installNote;
    }

    @Override
    public String version(Context context) {
        File exe = findExecutable(context);
        return exe == null ? "" : probeVersion(exe);
    }

    @Override
    public boolean isAvailable(Context context) {
        File exe = findExecutable(context);
        return exe != null && !probeVersion(exe).isEmpty();
    }

    @Override
    public String availabilityStatus(Context context) {
        File exe = findExecutable(context);
        if (exe == null) {
            return "UNAVAILABLE: " + binaryName + " not found in Android-visible paths";
        }
        String v = probeVersion(exe);
        if (v.isEmpty()) {
            return "UNAVAILABLE: " + binaryName + " could not be verified on this Android ABI";
        }
        return "AVAILABLE: " + name + " " + v;
    }

    @Override
    public boolean healthCheck(int internalPort, long timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:" + internalPort + "/").openConnection();
            conn.setConnectTimeout((int) Math.max(500, Math.min(timeoutMs, 5000)));
            conn.setReadTimeout((int) Math.max(500, Math.min(timeoutMs, 5000)));
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            return code > 0 && code < 500;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Verified executable path, or null when absent/unverifiable. */
    public File findExecutable(Context context) {
        List<File> candidates = new ArrayList<>();
        if (context != null) {
            File appBin = new File(context.getApplicationContext().getFilesDir(),
                    "runtimes/" + id + "/bin/" + binaryName);
            candidates.add(appBin);
            File appBinSimple = new File(context.getApplicationContext().getFilesDir(),
                    "runtimes/" + binaryName);
            candidates.add(appBinSimple);
        }
        for (String extra : extraPaths) {
            File f = new File(extra, binaryName);
            if (f.isFile()) candidates.add(f);
        }
        // Never scan System.getenv("PATH"): on a desktop host that finds x86_64 binaries,
        // and on Android it can find incompatible shell tools. Only app-private runtimes
        // and explicitly listed Android-compatible directories are trusted.
        for (File f : candidates) {
            if (isAndroidArm64Elf(f) && !probeVersion(f).isEmpty()) return f;
        }
        return null;
    }

    /** Verifies an arm64-v8a little-endian 64-bit ELF executable before executing it. */
    protected static boolean isAndroidArm64Elf(File f) {
        if (f == null || !f.isFile() || !f.canExecute()) return false;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] header = new byte[20];
            int read = 0;
            while (read < header.length) {
                int n = in.read(header, read, header.length - read);
                if (n < 0) return false;
                read += n;
            }
            return header[0] == 0x7f && header[1] == 'E' && header[2] == 'L' && header[3] == 'F'
                    && header[4] == 2   // ELFCLASS64
                    && header[5] == 1   // ELFDATA2LSB
                    && header[18] == (byte) 0xb7 && header[19] == 0; // EM_AARCH64
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Resolves the safe, port-bound start command shared by all external runtime adapters.
     * Returns an empty string for unsafe or unsupported commands.
     */
    protected static String resolvedStartCommand(DeploymentConfig config) {
        if (config == null || config.startCommand == null) return "";
        String command = config.startCommand.trim();
        if (command.isEmpty() || command.length() > 240) return "";
        int port = config.internalPort;
        if (port < DeploymentStorage.MIN_INTERNAL_PORT
                || port > DeploymentStorage.MAX_INTERNAL_PORT) return "";
        if (command.contains("${PORT}")) {
            command = command.replace("${PORT}", String.valueOf(port));
        }
        if (command.matches("(?s).*[$\\\";|&<>'`\\\\\\x00-\\x1f].*")) return "";
        return command.trim();
    }

    protected static boolean isAvailableBinary(File f) {
        return isAndroidArm64Elf(f) && !probeVersion(f).isEmpty();
    }

    protected static String probeVersion(File exe) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(exe.getAbsolutePath(), "--version");
            pb.redirectErrorStream(true);
            p = pb.start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            long deadline = System.currentTimeMillis() + 3000L;
            while (isAlive(p) && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (isAlive(p)) {
                p.destroy();
                return "";
            }
            if (p.exitValue() != 0) return "";
            if (line == null || line.trim().isEmpty() || line.length() > 120) return "";
            return SecretRedactor.redact(line.trim());
        } catch (Exception e) {
            return "";
        } finally {
            if (p != null && isAlive(p)) p.destroy();
        }
    }

    /** API 24-compatible liveness check (Process.isAlive requires API 26). */
    protected static boolean isAlive(Process p) {
        if (p == null) return false;
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    protected static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.US);
    }
}
