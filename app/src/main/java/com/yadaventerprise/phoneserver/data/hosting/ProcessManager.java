package com.yadaventerprise.phoneserver.data.hosting;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks deployment child processes created with an explicit argv (never a shell).
 *
 * <p>Processes run with the app UID, a restricted environment, bounded output capture and
 * an explicit timeout; logs are redacted before they reach {@link DeploymentLogger}.
 */
public final class ProcessManager {

    public static final long DEFAULT_TIMEOUT_MS = 120_000L;
    private static final int MAX_LOG_LINES = 300;
    private final Map<String, Process> processes = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> cancels = new ConcurrentHashMap<>();
    private final DeploymentLogger logger;

    public ProcessManager(DeploymentLogger logger) {
        this.logger = logger;
    }

    public static final class Result {
        public final int exitCode;
        public final List<String> output;
        public final boolean timedOut;
        public final boolean cancelled;

        Result(int exitCode, List<String> output, boolean timedOut, boolean cancelled) {
            this.exitCode = exitCode;
            this.output = Collections.unmodifiableList(output);
            this.timedOut = timedOut;
            this.cancelled = cancelled;
        }

        public boolean ok() {
            return !timedOut && !cancelled && exitCode == 0;
        }
    }

    /** Runs a bounded command to completion; returns null when cancelled. */
    public Result run(String deploymentId, File workingDir, List<String> argv,
                      Map<String, String> env, long timeoutMs, Collection<String> secrets) {
        if (argv == null || argv.isEmpty()) return new Result(-1, Collections.emptyList(), false, false);
        if (workingDir == null || !workingDir.isDirectory()) {
            return new Result(-1, Collections.emptyList(), false, false);
        }
        AtomicBoolean cancel = new AtomicBoolean(false);
        cancels.put(deploymentId, cancel);
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.directory(workingDir);
            pb.redirectErrorStream(true);
            pb.environment().clear();
            pb.environment().put("PATH", System.getenv("PATH") == null ? "" : System.getenv("PATH"));
            pb.environment().put("HOME", workingDir.getAbsolutePath());
            pb.environment().put("TMPDIR", workingDir.getAbsolutePath());
            if (env != null) {
                for (Map.Entry<String, String> e : env.entrySet()) {
                    if (DeploymentConfig.isValidEnvKey(e.getKey())) {
                        pb.environment().put(e.getKey(), e.getValue());
                    }
                }
            }
            synchronized (this) {
                if (cancel.get()) return new Result(-1, Collections.emptyList(), false, true);
                process = pb.start();
                processes.put(deploymentId, process);
            }
            List<String> lines = new ArrayList<>();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8));
            String line;
            long deadline = System.currentTimeMillis() + Math.max(1000L, timeoutMs);
            while ((line = reader.readLine()) != null) {
                if (cancel.get()) {
                    stop(deploymentId);
                    return new Result(-1, lines, false, true);
                }
                if (lines.size() < MAX_LOG_LINES) {
                    String clean = SecretRedactor.redact(line, secrets);
                    lines.add(clean);
                    logger.info(deploymentId, clean);
                }
                if (System.currentTimeMillis() > deadline) {
                    stop(deploymentId);
                    return new Result(-1, lines, true, false);
                }
            }
            deadline = System.currentTimeMillis() + 2000L;
            while (isAlive(process) && System.currentTimeMillis() < deadline) {
                if (cancel.get()) {
                    stop(deploymentId);
                    return new Result(-1, lines, false, true);
                }
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            int code = isAlive(process) ? -1 : process.exitValue();
            if (isAlive(process)) stop(deploymentId);
            return new Result(code, lines, isAlive(process), cancel.get());
        } catch (Exception e) {
            logger.error(deploymentId, "Process failed: " + e.getClass().getSimpleName(), secrets);
            return new Result(-1, Collections.emptyList(), false, cancel.get());
        } finally {
            synchronized (this) {
                if (process != null && processes.get(deploymentId) == process) {
                    processes.remove(deploymentId);
                }
                if (cancels.get(deploymentId) == cancel) cancels.remove(deploymentId);
            }
        }
    }

    /** Starts a long-lived child process; returns true if it stayed alive past startup grace. */
    public boolean start(String deploymentId, File workingDir, List<String> argv,
                         Map<String, String> env, Collection<String> secrets) {
        if (argv == null || argv.isEmpty() || workingDir == null || !workingDir.isDirectory()) {
            return false;
        }
        AtomicBoolean cancel = new AtomicBoolean(false);
        cancels.put(deploymentId, cancel);
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.directory(workingDir);
            pb.redirectErrorStream(true);
            pb.environment().clear();
            pb.environment().put("PATH", System.getenv("PATH") == null ? "" : System.getenv("PATH"));
            pb.environment().put("HOME", workingDir.getAbsolutePath());
            pb.environment().put("TMPDIR", workingDir.getAbsolutePath());
            if (env != null) {
                for (Map.Entry<String, String> e : env.entrySet()) {
                    if (DeploymentConfig.isValidEnvKey(e.getKey())) {
                        pb.environment().put(e.getKey(), e.getValue());
                    }
                }
            }
            final Process process;
            synchronized (this) {
                if (cancel.get()) return false;
                process = pb.start();
                processes.put(deploymentId, process);
            }
            Thread logThread = new Thread(() -> {
                try (BufferedReader logReader = new BufferedReader(new InputStreamReader(
                        process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    int count = 0;
                    while ((line = logReader.readLine()) != null && count++ < MAX_LOG_LINES) {
                        logger.info(deploymentId, SecretRedactor.redact(line, secrets));
                    }
                } catch (Exception ignored) {
                }
            }, "PhoneServer-deploy-log-" + deploymentId);
            logThread.setDaemon(true);
            logThread.start();
            // Short grace period so fast crashes are reported as startup failures.
            for (int i = 0; i < 6 && !cancel.get(); i++) {
                if (!isAlive(process)) {
                    stop(deploymentId);
                    return false;
                }
                try {
                    Thread.sleep(100L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return isAlive(process) && !cancel.get();
        } catch (Exception e) {
            logger.error(deploymentId, "Start failed: " + e.getClass().getSimpleName(), secrets);
            return false;
        } finally {
            if (cancels.get(deploymentId) == cancel) cancels.remove(deploymentId);
        }
    }

    public void cancel(String deploymentId) {
        AtomicBoolean flag = cancels.get(deploymentId);
        if (flag != null) flag.set(true);
        stop(deploymentId);
    }

    public void stop(String deploymentId) {
        Process p = processes.remove(deploymentId);
        if (p == null || !isAlive(p)) return;
        p.destroy();
        long deadline = System.currentTimeMillis() + 1500L;
        while (isAlive(p) && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (isAlive(p) && android.os.Build.VERSION.SDK_INT >= 26) {
            p.destroyForcibly();
        }
    }

    public boolean isRunning(String deploymentId) {
        Process p = processes.get(deploymentId);
        return p != null && isAlive(p);
    }

    public void stopAll() {
        for (String id : new ArrayList<>(processes.keySet())) stop(id);
    }

    private static boolean isAlive(Process p) {
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    public static String describeArgv(List<String> argv) {
        if (argv == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String part : argv) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(part.length() > 80 ? part.substring(0, 80) : part);
        }
        return SecretRedactor.redact(sb.toString().toLowerCase(Locale.US));
    }
}
