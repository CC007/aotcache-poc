package com.example.aotcache.launcher;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Handle to a running standalone Java 27 process launched by {@link StandaloneJvmRunner}.
 *
 * <p>Implements {@link AutoCloseable} with orderly graceful shutdown ({@code POST /actuator/shutdown}
 * followed by {@code SIGTERM} {@link Process#destroy()} and bounded {@code onExit} waiting before
 * {@link Process#destroyForcibly()}) so HotSpot reliably flushes {@code -XX:AOTCacheOutput} on exit.
 * If two-step fallback was negotiated, {@link #stopGracefully()} automatically invokes the second
 * {@code -XX:AOTMode=create} step and verifies that the target {@code .aot} cache file is non-empty.
 */
public final class RunningJvmProcess implements AutoCloseable {

    private final LaunchConfig config;
    private final AotCommandPlan commandPlan;
    private final Process process;
    private final ProcessOutputCollector outputCollector;
    private final TtfrMeasurement ttfrMeasurement;
    private final Object shutdownLock = new Object();

    private boolean shutdownCompleted;
    private int exitCode = Integer.MIN_VALUE;
    private ProcessLaunchException shutdownFailure;

    RunningJvmProcess(
            LaunchConfig config,
            AotCommandPlan commandPlan,
            Process process,
            ProcessOutputCollector outputCollector,
            TtfrMeasurement ttfrMeasurement
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.commandPlan = Objects.requireNonNull(commandPlan, "commandPlan must not be null");
        this.process = Objects.requireNonNull(process, "process must not be null");
        this.outputCollector = Objects.requireNonNull(outputCollector, "outputCollector must not be null");
        this.ttfrMeasurement = Objects.requireNonNull(ttfrMeasurement, "ttfrMeasurement must not be null");
    }

    public LaunchConfig config() {
        return config;
    }

    public AotCommandPlan commandPlan() {
        return commandPlan;
    }

    public long pid() {
        return process.pid();
    }

    public int port() {
        return config.port();
    }

    public URI baseUri() {
        return URI.create("http://127.0.0.1:" + config.port());
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    public TtfrMeasurement ttfr() {
        return ttfrMeasurement;
    }

    public HealthMetadataResponse healthMetadata() {
        return ttfrMeasurement.healthMetadata();
    }

    public ProcessOutputCollector outputCollector() {
        return outputCollector;
    }

    public Path stdoutLogFile() {
        return outputCollector.stdoutLogFile();
    }

    public Path stderrLogFile() {
        return outputCollector.stderrLogFile();
    }

    public List<String> recentStdoutLines() {
        return outputCollector.recentStdoutLines();
    }

    public List<String> recentStderrLines() {
        return outputCollector.recentStderrLines();
    }

    /**
     * Gracefully terminates the spawned JVM process, waits for clean exit, and finalizes/verifies
     * any AOT cache artifact when running in {@link AotMode#CREATE_CACHE}.
     *
     * <p>Concurrent callers block until shutdown and any AOT cache assembly complete, then observe
     * the same exit code or failure.
     *
     * @return the process exit code
     */
    public int stopGracefully() {
        synchronized (shutdownLock) {
            if (shutdownCompleted) {
                if (shutdownFailure != null) {
                    throw new ProcessLaunchException(shutdownFailure.getMessage(), shutdownFailure);
                }
                return exitCode;
            }

            try {
                int resolvedExit = performGracefulShutdown();
                this.exitCode = resolvedExit;
                this.shutdownCompleted = true;
                return resolvedExit;
            } catch (ProcessLaunchException e) {
                this.shutdownFailure = e;
                this.shutdownCompleted = true;
                throw e;
            } catch (RuntimeException e) {
                ProcessLaunchException wrapped = new ProcessLaunchException(
                        "Unexpected failure while stopping standalone JVM process", e);
                this.shutdownFailure = wrapped;
                this.shutdownCompleted = true;
                throw wrapped;
            }
        }
    }

    @Override
    public void close() {
        stopGracefully();
    }

    private int performGracefulShutdown() {
        Duration totalTimeout = config.gracefulShutdownTimeout();
        long deadlineNanos = System.nanoTime() + totalTimeout.toNanos();
        boolean forcedKill = false;

        try {
            if (process.isAlive()) {
                // Step 1: Attempt HTTP actuator shutdown if enabled by the application
                long remainingPostNanos = deadlineNanos - System.nanoTime();
                if (remainingPostNanos > 0L) {
                    Duration postBudget = Duration.ofNanos(
                            Math.min(remainingPostNanos, Duration.ofMillis(1_500).toNanos()));
                    int actuatorStatus = ReadinessPoller.trySendShutdownPost(
                            config.port(), config.shutdownPath(), postBudget);
                    if (actuatorStatus >= 200 && actuatorStatus < 300) {
                        long remainingAfterPostMs = Math.max(
                                1L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
                        long actuatorWaitMs = Math.min(
                                remainingAfterPostMs,
                                Math.min(2_500L, Math.max(250L, totalTimeout.toMillis() / 3))
                        );
                        process.waitFor(actuatorWaitMs, TimeUnit.MILLISECONDS);
                    }
                }
            }

            if (process.isAlive()) {
                // Step 2: Send orderly SIGTERM so HotSpot runs shutdown hooks and finalizes -XX:AOTCacheOutput
                process.destroy();
                long remainingMs = Math.max(100L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
                boolean exitedGracefully = process.waitFor(remainingMs, TimeUnit.MILLISECONDS);
                if (!exitedGracefully && process.isAlive()) {
                    forcedKill = true;
                    terminateProcessWithBoundedWait(process, Duration.ofSeconds(5));
                }
            }

            int resolvedExitCode = process.exitValue();
            outputCollector.awaitDrain(Duration.ofSeconds(2));

            if (forcedKill && config.aotMode() == AotMode.CREATE_CACHE) {
                throw new ProcessLaunchException(
                        "Process (pid=" + process.pid() + ") did not exit within graceful timeout ("
                                + totalTimeout.toMillis() + " ms) and required destroyForcibly(), preventing clean AOTCache flush."
                                + System.lineSeparator() + outputCollector.formatDiagnostics()
                );
            }

            if (config.aotMode() == AotMode.CREATE_CACHE) {
                finalizeAndVerifyAotCache(resolvedExitCode);
            }

            return resolvedExitCode;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            terminateProcessWithBoundedWait(process, Duration.ofSeconds(2));
            outputCollector.awaitDrain(Duration.ofMillis(500));
            throw new ProcessLaunchException("Interrupted while stopping standalone JVM process", e);
        }
    }

    private void finalizeAndVerifyAotCache(int resolvedExitCode) {
        if (commandPlan.requiresPostExitCreateStep()) {
            runTwoStepCacheAssembly();
        }
        Path aotFile = config.aotCacheFile();
        try {
            if (!Files.exists(aotFile) || Files.size(aotFile) <= 0L) {
                throw new ProcessLaunchException(
                        "Expected non-empty AOTCache file was not produced at " + aotFile
                                + " (exitCode=" + resolvedExitCode + ")."
                                + System.lineSeparator() + outputCollector.formatDiagnostics()
                );
            }
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to verify generated AOTCache file: " + aotFile, e);
        }
    }

    private void runTwoStepCacheAssembly() {
        Path aotConf = config.aotConfigFile();
        if (aotConf != null && !Files.exists(aotConf)) {
            throw new ProcessLaunchException(
                    "Two-step AOT recording did not produce configuration file at " + aotConf
                            + System.lineSeparator() + outputCollector.formatDiagnostics()
            );
        }

        List<String> createCmd = commandPlan.postExitCreateCommand();
        ProcessBuilder pb = new ProcessBuilder(createCmd);
        if (config.workingDirectory() != null) {
            pb.directory(config.workingDirectory().toFile());
        }

        Process createProc = null;
        ProcessOutputCollector createCollector = null;
        try {
            createProc = pb.start();
            String logPrefix = "aot-create-" + createProc.pid();
            createCollector = new ProcessOutputCollector(createProc, config.logDirectory(), logPrefix);

            boolean finished = createProc.waitFor(
                    Math.max(30_000L, config.gracefulShutdownTimeout().toMillis() * 2),
                    TimeUnit.MILLISECONDS
            );
            if (!finished) {
                terminateProcessWithBoundedWait(createProc, Duration.ofSeconds(5));
                createCollector.awaitDrain(Duration.ofSeconds(1));
                throw new ProcessLaunchException(
                        "Timed out running two-step -XX:AOTMode=create command: " + String.join(" ", createCmd)
                                + System.lineSeparator() + createCollector.formatDiagnostics()
                );
            }
            int createExit = createProc.exitValue();
            createCollector.awaitDrain(Duration.ofSeconds(2));
            if (createExit != 0) {
                throw new ProcessLaunchException(
                        "Two-step -XX:AOTMode=create failed with exit code " + createExit
                                + ": " + String.join(" ", createCmd)
                                + System.lineSeparator() + createCollector.formatDiagnostics()
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            terminateProcessWithBoundedWait(createProc, Duration.ofSeconds(5));
            throw new ProcessLaunchException("Interrupted during two-step AOTCache creation", e);
        } catch (IOException e) {
            terminateProcessWithBoundedWait(createProc, Duration.ofSeconds(5));
            throw new ProcessLaunchException("Failed to start two-step -XX:AOTMode=create process", e);
        } finally {
            if (createProc != null && createProc.isAlive()) {
                terminateProcessWithBoundedWait(createProc, Duration.ofSeconds(5));
            }
            if (createCollector != null) {
                boolean wasInterrupted = Thread.interrupted();
                try {
                    createCollector.awaitDrain(Duration.ofSeconds(1));
                } finally {
                    if (wasInterrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
    }

    static void terminateProcessWithBoundedWait(Process targetProcess, Duration waitBudget) {
        if (targetProcess == null || !targetProcess.isAlive()) {
            return;
        }
        boolean wasInterrupted = Thread.interrupted();
        try {
            targetProcess.destroy();
            long gracefulWaitMs = Math.max(50L, Math.min(500L, waitBudget.toMillis() / 4));
            if (!targetProcess.waitFor(gracefulWaitMs, TimeUnit.MILLISECONDS) && targetProcess.isAlive()) {
                targetProcess.destroyForcibly();
                long forceWaitMs = Math.max(100L, waitBudget.toMillis() - gracefulWaitMs);
                targetProcess.waitFor(forceWaitMs, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException ie) {
            wasInterrupted = true;
            targetProcess.destroyForcibly();
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
