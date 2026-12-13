package com.example.aotcache.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;

/**
 * Spawns, probes, and manages standalone Java 27 processes for AOTCache training and cold-start benchmarking.
 */
public final class StandaloneJvmRunner {

    private final AotFlagResolver aotFlagResolver;

    public StandaloneJvmRunner() {
        this(new AotFlagResolver());
    }

    public StandaloneJvmRunner(AotFlagResolver aotFlagResolver) {
        this.aotFlagResolver = Objects.requireNonNull(aotFlagResolver, "aotFlagResolver must not be null");
    }

    public AotFlagResolver aotFlagResolver() {
        return aotFlagResolver;
    }

    /**
     * Launches a standalone JVM according to {@code config}, measures high-resolution monotonic TTFR
     * until {@code HTTP 200} at the configured readiness path, and returns the live {@link RunningJvmProcess}.
     */
    public RunningJvmProcess start(LaunchConfig config) {
        Objects.requireNonNull(config, "config must not be null");

        if (!Files.isRegularFile(config.javaExecutable())) {
            throw new ProcessLaunchException("Java executable does not exist: " + config.javaExecutable());
        }
        if (!Files.isRegularFile(config.jarPath())) {
            throw new ProcessLaunchException("Target JAR file does not exist: " + config.jarPath());
        }

        LaunchConfig resolvedConfig = config.withResolvedPort();
        if (resolvedConfig.cleanDbDirectoryOnLaunch()) {
            DatabaseDirectoryManager.prepareCleanDirectory(resolvedConfig.dbDirectory());
        } else {
            try {
                Files.createDirectories(resolvedConfig.dbDirectory());
            } catch (IOException e) {
                throw new ProcessLaunchException(
                        "Failed to create database directory: " + resolvedConfig.dbDirectory(), e);
            }
        }

        AotCommandPlan commandPlan = aotFlagResolver.resolveCommandPlan(resolvedConfig, resolvedConfig.port());
        ProcessBuilder processBuilder = new ProcessBuilder(commandPlan.primaryCommand());
        if (resolvedConfig.workingDirectory() != null) {
            processBuilder.directory(resolvedConfig.workingDirectory().toFile());
        }

        Process process = null;
        ProcessOutputCollector collector = null;
        try {
            // Capture monotonic timestamp immediately before ProcessBuilder.start()
            long t0 = System.nanoTime();
            process = processBuilder.start();

            String logPrefix = "jvm-" + resolvedConfig.aotMode().name().toLowerCase(java.util.Locale.ROOT)
                    + "-port-" + resolvedConfig.port()
                    + "-pid-" + process.pid();
            collector = new ProcessOutputCollector(process, resolvedConfig.logDirectory(), logPrefix);

            TtfrMeasurement ttfr = ReadinessPoller.awaitFirstHttp200(
                    resolvedConfig.port(),
                    resolvedConfig.readinessPath(),
                    t0,
                    resolvedConfig.readinessTimeout(),
                    resolvedConfig.pollInterval(),
                    process,
                    collector
            );

            return new RunningJvmProcess(resolvedConfig, commandPlan, process, collector, ttfr);
        } catch (IOException e) {
            cleanupOnFailedStart(process, collector);
            throw new ProcessLaunchException(
                    "Failed to start standalone JVM process with command: "
                            + String.join(" ", commandPlan.primaryCommand()),
                    e
            );
        } catch (RuntimeException e) {
            cleanupOnFailedStart(process, collector);
            throw e;
        }
    }

    private static void cleanupOnFailedStart(Process process, ProcessOutputCollector collector) {
        if (process != null && process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
        if (collector != null) {
            collector.close();
        }
    }
}
