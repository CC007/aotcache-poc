package com.example.aotcache.benchmark;

import com.example.aotcache.contract.DatabaseEngine;
import com.example.aotcache.launcher.JavaExecutableResolver;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable configuration for a cold-start TTFR and post-startup latency benchmark suite.
 *
 * <p>Supports CLI flags ({@code --jar=<bootJar>}, {@code --aotMode=false|true|compare},
 * {@code --aotCache=<aotFile>}, {@code --dbEngine=h2|sqlite}, {@code --requests=<N>},
 * {@code --seed=<deterministicSeed>}, {@code --outputDir=<build/reports/perf>}) as well as
 * fallback JVM system properties forwarded by Gradle {@code JavaExec}.
 */
public record BenchmarkConfig(
        Path jarPath,
        BenchmarkAotMode aotMode,
        Path aotCacheFile,
        DatabaseEngine dbEngine,
        int requestCount,
        long seed,
        Path outputDir,
        Path javaExecutable,
        Path workDir,
        Duration readinessTimeout,
        Duration pollInterval,
        Duration requestTimeout,
        List<String> extraJvmArgs,
        List<String> extraAppArgs
) {

    public static final int DEFAULT_REQUEST_COUNT = 300;
    public static final long DEFAULT_SEED = 20_270_415L;
    public static final Path DEFAULT_OUTPUT_DIR = Path.of("build", "reports", "perf");
    public static final Duration DEFAULT_READINESS_TIMEOUT = Duration.ofSeconds(45);
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofMillis(1);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(15);

    public BenchmarkConfig {
        Objects.requireNonNull(jarPath, "jarPath must not be null");
        Objects.requireNonNull(aotMode, "aotMode must not be null");
        if (aotMode.requiresAotCacheFile() && aotCacheFile == null) {
            throw new IllegalArgumentException(
                    "aotCacheFile (--aotCache / -Daot.cache.file) is required when aotMode is " + aotMode.cliValue());
        }
        Objects.requireNonNull(dbEngine, "dbEngine must not be null");
        if (requestCount <= 0) {
            throw new IllegalArgumentException("requestCount must be >= 1, got: " + requestCount);
        }
        Objects.requireNonNull(outputDir, "outputDir must not be null");
        javaExecutable = (javaExecutable == null ? JavaExecutableResolver.resolveDefault() : javaExecutable)
                .toAbsolutePath()
                .normalize();
        jarPath = jarPath.toAbsolutePath().normalize();
        aotCacheFile = aotCacheFile == null ? null : aotCacheFile.toAbsolutePath().normalize();
        outputDir = outputDir.toAbsolutePath().normalize();
        workDir = (workDir == null ? outputDir.resolve("work") : workDir).toAbsolutePath().normalize();
        readinessTimeout = readinessTimeout == null ? DEFAULT_READINESS_TIMEOUT : readinessTimeout;
        pollInterval = pollInterval == null ? DEFAULT_POLL_INTERVAL : pollInterval;
        requestTimeout = requestTimeout == null ? DEFAULT_REQUEST_TIMEOUT : requestTimeout;
        if (readinessTimeout.isZero() || readinessTimeout.isNegative()) {
            throw new IllegalArgumentException("readinessTimeout must be positive");
        }
        if (pollInterval.isNegative()) {
            throw new IllegalArgumentException("pollInterval must not be negative");
        }
        if (requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
        extraJvmArgs = extraJvmArgs == null ? List.of() : List.copyOf(extraJvmArgs);
        extraAppArgs = extraAppArgs == null ? List.of() : List.copyOf(extraAppArgs);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Parses CLI arguments and current JVM system properties into a {@link BenchmarkConfig}.
     * Explicit CLI flags take precedence over system properties.
     */
    public static BenchmarkConfig fromArgsAndSystemProperties(String[] args) {
        return fromArgsAndProperties(args, System.getProperties());
    }

    public static BenchmarkConfig fromArgsAndProperties(String[] args, Map<?, ?> systemProperties) {
        Map<String, String> cli = parseCliArgs(args);

        String jarRaw = firstNonBlank(
                cli.get("jar"),
                prop(systemProperties, "store.app.jar"),
                prop(systemProperties, "perf.jar")
        );
        if (jarRaw == null) {
            throw new IllegalArgumentException(
                    "Missing target application JAR; specify --jar=<bootJar> or -Dstore.app.jar=<bootJar>");
        }

        String aotModeRaw = firstNonBlank(
                cli.get("aotmode"),
                cli.get("aot-mode"),
                cli.get("aot"),
                prop(systemProperties, "aot.cache.mode"),
                prop(systemProperties, "perf.aotMode")
        );
        BenchmarkAotMode aotMode = BenchmarkAotMode.fromStringOrDefault(aotModeRaw, BenchmarkAotMode.COMPARE);

        String aotCacheRaw = firstNonBlank(
                cli.get("aotcache"),
                cli.get("aot-cache"),
                prop(systemProperties, "aot.cache.file"),
                prop(systemProperties, "perf.aotCache")
        );
        Path aotCachePath = aotCacheRaw == null ? null : Path.of(aotCacheRaw);

        String dbEngineRaw = firstNonBlank(
                cli.get("dbengine"),
                cli.get("db-engine"),
                prop(systemProperties, "db.engine"),
                prop(systemProperties, "app.db.engine"),
                prop(systemProperties, "perf.dbEngine")
        );
        DatabaseEngine dbEngine = DatabaseEngine.fromPropertyOrDefault(dbEngineRaw, DatabaseEngine.H2);

        String requestsRaw = firstNonBlank(
                cli.get("requests"),
                cli.get("request-count"),
                prop(systemProperties, "perf.requests")
        );
        int requests = requestsRaw == null ? DEFAULT_REQUEST_COUNT : parsePositiveInt("--requests", requestsRaw);

        String seedRaw = firstNonBlank(
                cli.get("seed"),
                prop(systemProperties, "perf.seed")
        );
        long seed = seedRaw == null ? DEFAULT_SEED : parseLong("--seed", seedRaw);

        String outputDirRaw = firstNonBlank(
                cli.get("outputdir"),
                cli.get("output-dir"),
                prop(systemProperties, "perf.report.dir"),
                prop(systemProperties, "perf.outputDir")
        );
        Path outputDir = outputDirRaw == null ? DEFAULT_OUTPUT_DIR : Path.of(outputDirRaw);

        String javaExecRaw = firstNonBlank(
                cli.get("java"),
                cli.get("javaexecutable"),
                prop(systemProperties, "java.executable")
        );
        Path javaExec = javaExecRaw == null ? JavaExecutableResolver.resolveDefault() : Path.of(javaExecRaw);

        String workDirRaw = firstNonBlank(
                cli.get("workdir"),
                cli.get("work-dir"),
                prop(systemProperties, "perf.work.dir")
        );
        Path workDir = workDirRaw == null ? outputDir.resolve("work") : Path.of(workDirRaw);

        return builder()
                .jarPath(Path.of(jarRaw))
                .aotMode(aotMode)
                .aotCacheFile(aotCachePath)
                .dbEngine(dbEngine)
                .requestCount(requests)
                .seed(seed)
                .outputDir(outputDir)
                .javaExecutable(javaExec)
                .workDir(workDir)
                .build();
    }

    private static Map<String, String> parseCliArgs(String[] args) {
        Map<String, String> parsed = new LinkedHashMap<>();
        if (args == null) {
            return parsed;
        }
        for (int i = 0; i < args.length; i++) {
            String raw = args[i];
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String trimmed = raw.trim();
            if (!trimmed.startsWith("--")) {
                throw new IllegalArgumentException(
                        "Unsupported CLI argument '" + raw + "'; expected --key=value format");
            }
            String body = trimmed.substring(2);
            int eq = body.indexOf('=');
            if (eq > 0) {
                String key = body.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String val = body.substring(eq + 1).trim();
                parsed.put(key, val);
            } else if (eq < 0 && i + 1 < args.length && !args[i + 1].trim().startsWith("--")) {
                String key = body.trim().toLowerCase(Locale.ROOT);
                String val = args[++i].trim();
                parsed.put(key, val);
            } else {
                throw new IllegalArgumentException(
                        "Invalid CLI option '" + raw + "'; expected --key=value");
            }
        }
        return parsed;
    }

    private static String prop(Map<?, ?> props, String key) {
        if (props == null) {
            return null;
        }
        Object v = props.get(key);
        return v == null ? null : v.toString();
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private static int parsePositiveInt(String flag, String raw) {
        try {
            int value = Integer.parseInt(raw.trim());
            if (value <= 0) {
                throw new IllegalArgumentException(flag + " must be >= 1, got: " + raw);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid integer for " + flag + ": '" + raw + "'", ex);
        }
    }

    private static long parseLong(String flag, String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid long value for " + flag + ": '" + raw + "'", ex);
        }
    }

    public static final class Builder {
        private Path jarPath;
        private BenchmarkAotMode aotMode = BenchmarkAotMode.COMPARE;
        private Path aotCacheFile;
        private DatabaseEngine dbEngine = DatabaseEngine.H2;
        private int requestCount = DEFAULT_REQUEST_COUNT;
        private long seed = DEFAULT_SEED;
        private Path outputDir = DEFAULT_OUTPUT_DIR;
        private Path javaExecutable;
        private Path workDir;
        private Duration readinessTimeout = DEFAULT_READINESS_TIMEOUT;
        private Duration pollInterval = DEFAULT_POLL_INTERVAL;
        private Duration requestTimeout = DEFAULT_REQUEST_TIMEOUT;
        private List<String> extraJvmArgs = List.of();
        private List<String> extraAppArgs = List.of();

        private Builder() {
        }

        public Builder jarPath(Path jarPath) {
            this.jarPath = jarPath;
            return this;
        }

        public Builder aotMode(BenchmarkAotMode aotMode) {
            this.aotMode = aotMode;
            return this;
        }

        public Builder aotCacheFile(Path aotCacheFile) {
            this.aotCacheFile = aotCacheFile;
            return this;
        }

        public Builder dbEngine(DatabaseEngine dbEngine) {
            this.dbEngine = dbEngine;
            return this;
        }

        public Builder requestCount(int requestCount) {
            this.requestCount = requestCount;
            return this;
        }

        public Builder seed(long seed) {
            this.seed = seed;
            return this;
        }

        public Builder outputDir(Path outputDir) {
            this.outputDir = outputDir;
            return this;
        }

        public Builder javaExecutable(Path javaExecutable) {
            this.javaExecutable = javaExecutable;
            return this;
        }

        public Builder workDir(Path workDir) {
            this.workDir = workDir;
            return this;
        }

        public Builder readinessTimeout(Duration readinessTimeout) {
            this.readinessTimeout = readinessTimeout;
            return this;
        }

        public Builder pollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
            return this;
        }

        public Builder requestTimeout(Duration requestTimeout) {
            this.requestTimeout = requestTimeout;
            return this;
        }

        public Builder extraJvmArgs(List<String> extraJvmArgs) {
            this.extraJvmArgs = extraJvmArgs == null ? List.of() : List.copyOf(extraJvmArgs);
            return this;
        }

        public Builder extraAppArgs(List<String> extraAppArgs) {
            this.extraAppArgs = extraAppArgs == null ? List.of() : List.copyOf(extraAppArgs);
            return this;
        }

        public BenchmarkConfig build() {
            return new BenchmarkConfig(
                    jarPath,
                    aotMode,
                    aotCacheFile,
                    dbEngine,
                    requestCount,
                    seed,
                    outputDir,
                    javaExecutable,
                    workDir,
                    readinessTimeout,
                    pollInterval,
                    requestTimeout,
                    extraJvmArgs,
                    extraAppArgs
            );
        }
    }
}
