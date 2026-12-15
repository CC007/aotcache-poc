package com.example.aotcache.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Resolves Project Leyden JVM AOT flags and command lines for {@link AotMode#NONE},
 * {@link AotMode#USE_CACHE}, and {@link AotMode#CREATE_CACHE}.
 *
 * <p>On JDK 26/27+, {@link AotMode#CREATE_CACHE} uses single-command {@code -XX:AOTCacheOutput=<aotFile>}.
 * If {@code -XX:AOTCacheOutput} is unrecognized by an overridden {@code -PjavaVersion} runtime (such as JDK 24/25),
 * it automatically falls back to two-step {@code -XX:AOTMode=record -XX:AOTConfiguration=<aotConfigFile>}
 * during the server run followed by {@code -XX:AOTMode=create -XX:AOTConfiguration=<aotConfigFile>
 * -XX:AOTCache=<aotFile> -jar <jarPath>} after graceful shutdown.
 */
public final class AotFlagResolver {

    private static final Map<Path, Boolean> SINGLE_STEP_SUPPORT_CACHE = new ConcurrentHashMap<>();
    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(10);

    private final Predicate<Path> singleStepAotCacheOutputDetector;

    public AotFlagResolver() {
        this(AotFlagResolver::probeSingleStepAotCacheOutputSupport);
    }

    /**
     * Package/public constructor allowing deterministic testing of single-step vs two-step fallback paths.
     */
    public AotFlagResolver(Predicate<Path> singleStepAotCacheOutputDetector) {
        this.singleStepAotCacheOutputDetector = Objects.requireNonNull(
                singleStepAotCacheOutputDetector, "singleStepAotCacheOutputDetector must not be null");
    }

    /**
     * Validates AOT prerequisites, cleans stale training outputs when creating a cache, and builds
     * the full command plan for the given {@link LaunchConfig} and resolved HTTP port.
     */
    public AotCommandPlan resolveCommandPlan(LaunchConfig config, int boundPort) {
        Objects.requireNonNull(config, "config must not be null");
        if (boundPort <= 0 || boundPort > 65535) {
            throw new IllegalArgumentException("boundPort must be between 1 and 65535, got: " + boundPort);
        }

        return switch (config.aotMode()) {
            case NONE -> new AotCommandPlan(
                    AotMode.NONE,
                    false,
                    buildJvmCommand(config, List.of(), config.buildApplicationArguments(boundPort)),
                    List.of()
            );
            case USE_CACHE -> {
                Path aotFile = validateExistingAotCache(config.aotCacheFile());
                List<String> aotFlags = List.of("-XX:AOTCache=" + aotFile);
                yield new AotCommandPlan(
                        AotMode.USE_CACHE,
                        false,
                        buildJvmCommand(config, aotFlags, config.buildApplicationArguments(boundPort)),
                        List.of()
                );
            }
            case CREATE_CACHE -> prepareCreateCachePlan(config, boundPort);
        };
    }

    /**
     * Validates that the target {@code .aot} file exists, is a regular file, and is non-empty.
     */
    public static Path validateExistingAotCache(Path aotCacheFile) {
        if (aotCacheFile == null) {
            throw new ProcessLaunchException("AOTCache file path must not be null for USE_CACHE mode");
        }
        Path normalized = aotCacheFile.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new ProcessLaunchException("AOTCache file does not exist: " + normalized);
        }
        if (!Files.isRegularFile(normalized)) {
            throw new ProcessLaunchException("AOTCache path is not a regular file: " + normalized);
        }
        try {
            long size = Files.size(normalized);
            if (size <= 0L) {
                throw new ProcessLaunchException("AOTCache file is empty (0 bytes): " + normalized);
            }
            return normalized;
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to inspect AOTCache file size: " + normalized, e);
        }
    }

    /**
     * Ensures parent directories exist and deletes any stale {@code .aot} (and {@code .aotconf}) files
     * prior to starting an AOT training run.
     */
    public static void prepareCleanCacheOutputPaths(Path aotCacheFile, Path aotConfigFile) {
        if (aotCacheFile == null) {
            throw new ProcessLaunchException("AOTCache output file path must not be null for CREATE_CACHE mode");
        }
        try {
            Path normalizedAot = aotCacheFile.toAbsolutePath().normalize();
            if (normalizedAot.getParent() != null) {
                Files.createDirectories(normalizedAot.getParent());
            }
            Files.deleteIfExists(normalizedAot);

            if (aotConfigFile != null) {
                Path normalizedConf = aotConfigFile.toAbsolutePath().normalize();
                if (normalizedConf.getParent() != null) {
                    Files.createDirectories(normalizedConf.getParent());
                }
                Files.deleteIfExists(normalizedConf);
            }
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to prepare clean AOT output paths for " + aotCacheFile, e);
        }
    }

    /**
     * Probes whether the given Java launcher binary recognizes {@code -XX:AOTCacheOutput} (cached per path).
     */
    public static boolean probeSingleStepAotCacheOutputSupport(Path javaExecutable) {
        Objects.requireNonNull(javaExecutable, "javaExecutable must not be null");
        Path normalized = javaExecutable.toAbsolutePath().normalize();
        return SINGLE_STEP_SUPPORT_CACHE.computeIfAbsent(normalized, AotFlagResolver::executeAotCacheOutputProbe);
    }

    private AotCommandPlan prepareCreateCachePlan(LaunchConfig config, int boundPort) {
        Path aotFile = config.aotCacheFile();
        Path aotConfigFile = config.aotConfigFile();
        prepareCleanCacheOutputPaths(aotFile, aotConfigFile);

        boolean supportsSingleStep = singleStepAotCacheOutputDetector.test(config.javaExecutable());
        if (supportsSingleStep) {
            List<String> aotFlags = List.of("-XX:AOTCacheOutput=" + aotFile);
            List<String> primaryCmd = buildJvmCommand(config, aotFlags, config.buildApplicationArguments(boundPort));
            return new AotCommandPlan(AotMode.CREATE_CACHE, false, primaryCmd, List.of());
        }

        List<String> recordFlags = List.of(
                "-XX:AOTMode=record",
                "-XX:AOTConfiguration=" + aotConfigFile
        );
        List<String> primaryCmd = buildJvmCommand(config, recordFlags, config.buildApplicationArguments(boundPort));

        List<String> createFlags = List.of(
                "-XX:AOTMode=create",
                "-XX:AOTConfiguration=" + aotConfigFile,
                "-XX:AOTCache=" + aotFile
        );
        List<String> createCmd = buildJvmCommand(config, createFlags, List.of());

        return new AotCommandPlan(AotMode.CREATE_CACHE, true, primaryCmd, createCmd);
    }

    private static List<String> buildJvmCommand(
            LaunchConfig config,
            List<String> aotFlags,
            List<String> appArgs
    ) {
        List<String> cmd = new ArrayList<>(4 + aotFlags.size() + config.extraJvmArgs().size() + appArgs.size());
        cmd.add(config.javaExecutable().toString());
        cmd.addAll(aotFlags);
        cmd.addAll(config.extraJvmArgs());
        cmd.add("-jar");
        cmd.add(config.jarPath().toString());
        cmd.addAll(appArgs);
        return List.copyOf(cmd);
    }

    private static boolean executeAotCacheOutputProbe(Path javaExecutable) {
        return executeAotCacheOutputProbe(javaExecutable, PROBE_TIMEOUT);
    }

    static boolean executeAotCacheOutputProbe(Path javaExecutable, Duration timeout) {
        Objects.requireNonNull(javaExecutable, "javaExecutable must not be null");
        Objects.requireNonNull(timeout, "timeout must not be null");

        Path probeOutputFile = null;
        Process process = null;
        try {
            probeOutputFile = Files.createTempFile("aot-flag-probe-", ".log");
            // Query HotSpot VM flags via -XX:+PrintFlagsFinal -version, redirecting output to disk so
            // waitFor(timeout) cannot be blocked by an unread pipe or hung launcher process.
            process = new ProcessBuilder(
                    javaExecutable.toString(),
                    "-XX:+PrintFlagsFinal",
                    "-version"
            ).redirectErrorStream(true)
                    .redirectOutput(probeOutputFile.toFile())
                    .start();

            long timeoutMs = Math.max(1L, timeout.toMillis());
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                terminateProbeProcess(process);
                return false;
            }
            String output = Files.readString(probeOutputFile, StandardCharsets.UTF_8);
            return output.contains("AOTCacheOutput");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            terminateProbeProcess(process);
            return false;
        } catch (IOException e) {
            terminateProbeProcess(process);
            return false;
        } finally {
            if (probeOutputFile != null) {
                try {
                    Files.deleteIfExists(probeOutputFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void terminateProbeProcess(Process process) {
        if (process == null || !process.isAlive()) {
            return;
        }
        process.destroyForcibly();
        boolean interrupted = Thread.interrupted();
        try {
            process.waitFor(2, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            interrupted = true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
