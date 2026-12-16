package com.example.aotcache.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/**
 * Immutable configuration for a cold-start TTFR and post-startup weighted latency benchmark suite.
 */
public record BenchmarkConfig(
        Path storeAppJar,
        AotMode aotMode,
        Path aotCacheFile,
        Path reportDir,
        int requestCount,
        long seed,
        int movingAverageWindow,
        Duration pollInterval,
        Duration startupTimeout,
        Duration requestTimeout,
        Path javaExecutable,
        List<String> extraJvmArgs
) {

    public static final String PROP_STORE_APP_JAR = "store.app.jar";
    public static final String PROP_AOT_CACHE_MODE = "aot.cache.mode";
    public static final String PROP_AOT_CACHE_FILE = "aot.cache.file";
    public static final String PROP_PERF_REPORT_DIR = "perf.report.dir";
    public static final String PROP_PERF_REQUESTS = "perf.requests";
    public static final String PROP_PERF_SEED = "perf.seed";
    public static final String PROP_MOVING_AVG_WINDOW = "perf.moving.avg.window";
    public static final String PROP_POLL_INTERVAL_MS = "perf.poll.interval.ms";
    public static final String PROP_STARTUP_TIMEOUT_MS = "perf.startup.timeout.ms";
    public static final String PROP_REQUEST_TIMEOUT_MS = "perf.request.timeout.ms";

    public static final int DEFAULT_REQUEST_COUNT = 200;
    public static final long DEFAULT_SEED = 20270327L;
    public static final int DEFAULT_MOVING_AVERAGE_WINDOW = 10;
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofMillis(3);
    public static final Duration DEFAULT_STARTUP_TIMEOUT = Duration.ofSeconds(60);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(10);

    public BenchmarkConfig {
        Objects.requireNonNull(aotMode, "aotMode");
        Objects.requireNonNull(reportDir, "reportDir");
        Objects.requireNonNull(pollInterval, "pollInterval");
        Objects.requireNonNull(startupTimeout, "startupTimeout");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(javaExecutable, "javaExecutable");
        if (requestCount < 0) {
            throw new IllegalArgumentException("requestCount must be >= 0, got: " + requestCount);
        }
        if (movingAverageWindow <= 0) {
            throw new IllegalArgumentException("movingAverageWindow must be > 0, got: " + movingAverageWindow);
        }
        if (pollInterval.isNegative() || pollInterval.isZero()) {
            throw new IllegalArgumentException("pollInterval must be positive, got: " + pollInterval);
        }
        if (startupTimeout.isNegative() || startupTimeout.isZero()) {
            throw new IllegalArgumentException("startupTimeout must be positive, got: " + startupTimeout);
        }
        if (requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("requestTimeout must be positive, got: " + requestTimeout);
        }
        if (aotMode.runsAotCache() && aotCacheFile == null) {
            throw new IllegalArgumentException(
                    "aotCacheFile is required when aotMode is " + aotMode.propertyValue());
        }
        extraJvmArgs = extraJvmArgs == null ? List.of() : List.copyOf(extraJvmArgs);
    }

    public static Path currentJavaExecutable() {
        return ProcessHandle.current()
                .info()
                .command()
                .map(Path::of)
                .orElseGet(() -> {
                    String javaHome = System.getProperty("java.home");
                    String binary = System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java";
                    return Path.of(javaHome, "bin", binary);
                });
    }

    public static BenchmarkConfig fromSystemProperties() {
        return fromProperties(System.getProperties(), true);
    }

    public static BenchmarkConfig fromProperties(Properties properties, boolean validateInputFilesExist) {
        Objects.requireNonNull(properties, "properties");

        AotMode mode = AotMode.parse(properties.getProperty(PROP_AOT_CACHE_MODE, AotMode.COMPARE.propertyValue()));

        String rawJar = properties.getProperty(PROP_STORE_APP_JAR);
        if (rawJar == null || rawJar.isBlank()) {
            throw new IllegalArgumentException("Missing required system property -D" + PROP_STORE_APP_JAR);
        }
        Path jarPath = Path.of(rawJar.trim()).toAbsolutePath().normalize();
        if (validateInputFilesExist && !Files.isRegularFile(jarPath)) {
            throw new IllegalArgumentException("store.app.jar does not exist or is not a file: " + jarPath);
        }

        String rawAotCache = properties.getProperty(PROP_AOT_CACHE_FILE);
        Path aotCachePath = null;
        if (rawAotCache != null && !rawAotCache.isBlank()) {
            aotCachePath = Path.of(rawAotCache.trim()).toAbsolutePath().normalize();
        }
        if (mode.runsAotCache()) {
            if (aotCachePath == null) {
                throw new IllegalArgumentException(
                        "Missing required system property -D" + PROP_AOT_CACHE_FILE + " for mode " + mode.propertyValue());
            }
            if (validateInputFilesExist && !Files.isRegularFile(aotCachePath)) {
                throw new IllegalArgumentException("aot.cache.file does not exist or is not a file: " + aotCachePath);
            }
        }

        String rawReportDir = properties.getProperty(PROP_PERF_REPORT_DIR, "build/reports/perf");
        Path reportDir = Path.of(rawReportDir.trim()).toAbsolutePath().normalize();

        int requestCount = parseIntProperty(properties, PROP_PERF_REQUESTS, DEFAULT_REQUEST_COUNT);
        long seed = parseLongProperty(properties, PROP_PERF_SEED, DEFAULT_SEED);
        int movingAvgWindow = parseIntProperty(properties, PROP_MOVING_AVG_WINDOW, DEFAULT_MOVING_AVERAGE_WINDOW);
        Duration pollInterval = Duration.ofMillis(
                parseLongProperty(properties, PROP_POLL_INTERVAL_MS, DEFAULT_POLL_INTERVAL.toMillis()));
        Duration startupTimeout = Duration.ofMillis(
                parseLongProperty(properties, PROP_STARTUP_TIMEOUT_MS, DEFAULT_STARTUP_TIMEOUT.toMillis()));
        Duration requestTimeout = Duration.ofMillis(
                parseLongProperty(properties, PROP_REQUEST_TIMEOUT_MS, DEFAULT_REQUEST_TIMEOUT.toMillis()));

        return new BenchmarkConfig(
                jarPath,
                mode,
                aotCachePath,
                reportDir,
                requestCount,
                seed,
                movingAvgWindow,
                pollInterval,
                startupTimeout,
                requestTimeout,
                currentJavaExecutable(),
                List.of()
        );
    }

    private static int parseIntProperty(Properties properties, String key, int defaultValue) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid integer for -D" + key + ": '" + raw + "'", ex);
        }
    }

    private static long parseLongProperty(Properties properties, String key, long defaultValue) {
        String raw = properties.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid long for -D" + key + ": '" + raw + "'", ex);
        }
    }
}
