package com.example.aotcache.launcher;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration for spawning, probing, and stopping a standalone Java 27 process.
 */
public record LaunchConfig(
        Path javaExecutable,
        Path jarPath,
        int port,
        DatabaseEngine dbEngine,
        Path dbDirectory,
        boolean cleanDbDirectoryOnLaunch,
        AotMode aotMode,
        Path aotCacheFile,
        Path aotConfigFile,
        List<String> extraJvmArgs,
        List<String> extraAppArgs,
        String readinessPath,
        String shutdownPath,
        Duration readinessTimeout,
        Duration pollInterval,
        Duration gracefulShutdownTimeout,
        Path logDirectory,
        Path workingDirectory
) {

    public static final String DEFAULT_READINESS_PATH = "/api/health";
    public static final String DEFAULT_SHUTDOWN_PATH = "/actuator/shutdown";
    public static final Duration DEFAULT_READINESS_TIMEOUT = Duration.ofSeconds(45);
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofMillis(1);
    public static final Duration DEFAULT_GRACEFUL_SHUTDOWN_TIMEOUT = Duration.ofSeconds(20);

    public LaunchConfig {
        Objects.requireNonNull(javaExecutable, "javaExecutable must not be null");
        Objects.requireNonNull(jarPath, "jarPath must not be null");
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 0 (ephemeral) and 65535, got: " + port);
        }
        Objects.requireNonNull(dbEngine, "dbEngine must not be null");
        Objects.requireNonNull(dbDirectory, "dbDirectory must not be null");
        Objects.requireNonNull(aotMode, "aotMode must not be null");
        if (aotMode != AotMode.NONE && aotCacheFile == null) {
            throw new IllegalArgumentException("aotCacheFile is required when aotMode is " + aotMode);
        }
        extraJvmArgs = extraJvmArgs == null ? List.of() : List.copyOf(extraJvmArgs);
        extraAppArgs = extraAppArgs == null ? List.of() : List.copyOf(extraAppArgs);
        readinessPath = normalizeEndpointPath(readinessPath, DEFAULT_READINESS_PATH);
        shutdownPath = normalizeEndpointPath(shutdownPath, DEFAULT_SHUTDOWN_PATH);
        Objects.requireNonNull(readinessTimeout, "readinessTimeout must not be null");
        if (readinessTimeout.isZero() || readinessTimeout.isNegative()) {
            throw new IllegalArgumentException("readinessTimeout must be positive");
        }
        Objects.requireNonNull(pollInterval, "pollInterval must not be null");
        if (pollInterval.isNegative()) {
            throw new IllegalArgumentException("pollInterval must not be negative");
        }
        Objects.requireNonNull(gracefulShutdownTimeout, "gracefulShutdownTimeout must not be null");
        if (gracefulShutdownTimeout.isZero() || gracefulShutdownTimeout.isNegative()) {
            throw new IllegalArgumentException("gracefulShutdownTimeout must be positive");
        }
        javaExecutable = javaExecutable.toAbsolutePath().normalize();
        jarPath = jarPath.toAbsolutePath().normalize();
        dbDirectory = dbDirectory.toAbsolutePath().normalize();
        aotCacheFile = aotCacheFile == null ? null : aotCacheFile.toAbsolutePath().normalize();
        if (aotConfigFile != null) {
            aotConfigFile = aotConfigFile.toAbsolutePath().normalize();
        } else if (aotCacheFile != null) {
            aotConfigFile = deriveDefaultAotConfigFile(aotCacheFile);
        }
        logDirectory = (logDirectory == null
                ? Path.of("build", "process-logs")
                : logDirectory).toAbsolutePath().normalize();
        workingDirectory = workingDirectory == null ? null : workingDirectory.toAbsolutePath().normalize();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Resolves an explicit port or allocates an ephemeral port when {@code port == 0}.
     */
    public LaunchConfig withResolvedPort() {
        if (port > 0) {
            return this;
        }
        int allocated = PortAllocator.allocateAvailablePort();
        return new LaunchConfig(
                javaExecutable,
                jarPath,
                allocated,
                dbEngine,
                dbDirectory,
                cleanDbDirectoryOnLaunch,
                aotMode,
                aotCacheFile,
                aotConfigFile,
                extraJvmArgs,
                extraAppArgs,
                readinessPath,
                shutdownPath,
                readinessTimeout,
                pollInterval,
                gracefulShutdownTimeout,
                logDirectory,
                workingDirectory
        );
    }

    /**
     * Builds the application arguments passed after {@code -jar <jarPath>}.
     */
    public List<String> buildApplicationArguments(int boundPort) {
        List<String> args = new ArrayList<>(3 + extraAppArgs.size());
        args.add("--server.port=" + boundPort);
        args.add("--app.db.engine=" + dbEngine.cliValue());
        args.add("--app.db.dir=" + dbDirectory);
        args.addAll(extraAppArgs);
        return List.copyOf(args);
    }

    private static Path deriveDefaultAotConfigFile(Path aotFile) {
        String name = aotFile.getFileName().toString();
        String confName = name.endsWith(".aot")
                ? name.substring(0, name.length() - 4) + ".aotconf"
                : name + ".aotconf";
        Path parent = aotFile.getParent();
        return parent == null ? Path.of(confName) : parent.resolve(confName);
    }

    private static String normalizeEndpointPath(String path, String defaultValue) {
        if (path == null || path.isBlank()) {
            return defaultValue;
        }
        String trimmed = path.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    public static final class Builder {
        private Path javaExecutable;
        private Path jarPath;
        private int port = 0;
        private DatabaseEngine dbEngine = DatabaseEngine.H2;
        private Path dbDirectory;
        private boolean cleanDbDirectoryOnLaunch = true;
        private AotMode aotMode = AotMode.NONE;
        private Path aotCacheFile;
        private Path aotConfigFile;
        private final List<String> extraJvmArgs = new ArrayList<>();
        private final List<String> extraAppArgs = new ArrayList<>();
        private String readinessPath = DEFAULT_READINESS_PATH;
        private String shutdownPath = DEFAULT_SHUTDOWN_PATH;
        private Duration readinessTimeout = DEFAULT_READINESS_TIMEOUT;
        private Duration pollInterval = DEFAULT_POLL_INTERVAL;
        private Duration gracefulShutdownTimeout = DEFAULT_GRACEFUL_SHUTDOWN_TIMEOUT;
        private Path logDirectory = Path.of("build", "process-logs");
        private Path workingDirectory;

        private Builder() {
        }

        public Builder javaExecutable(Path javaExecutable) {
            this.javaExecutable = javaExecutable;
            return this;
        }

        public Builder jarPath(Path jarPath) {
            this.jarPath = jarPath;
            return this;
        }

        /**
         * Explicit HTTP port, or {@code 0} (default) to allocate an ephemeral loopback port automatically.
         */
        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder dbEngine(DatabaseEngine dbEngine) {
            this.dbEngine = Objects.requireNonNull(dbEngine, "dbEngine must not be null");
            return this;
        }

        /**
         * Accepts any enum (e.g., {@code :api-contract}'s {@code DatabaseEngine}) by enum constant name.
         */
        public Builder dbEngine(Enum<?> dbEngineEnum) {
            this.dbEngine = DatabaseEngine.fromEnum(dbEngineEnum);
            return this;
        }

        /**
         * Accepts {@code "h2"} or {@code "sqlite"} case-insensitively.
         */
        public Builder dbEngine(String dbEngineName) {
            this.dbEngine = DatabaseEngine.fromString(dbEngineName);
            return this;
        }

        public Builder dbDirectory(Path dbDirectory) {
            this.dbDirectory = dbDirectory;
            return this;
        }

        public Builder cleanDbDirectoryOnLaunch(boolean cleanDbDirectoryOnLaunch) {
            this.cleanDbDirectoryOnLaunch = cleanDbDirectoryOnLaunch;
            return this;
        }

        public Builder aotMode(AotMode aotMode) {
            this.aotMode = Objects.requireNonNull(aotMode, "aotMode must not be null");
            return this;
        }

        public Builder aotCacheFile(Path aotCacheFile) {
            this.aotCacheFile = aotCacheFile;
            return this;
        }

        public Builder aotConfigFile(Path aotConfigFile) {
            this.aotConfigFile = aotConfigFile;
            return this;
        }

        public Builder extraJvmArgs(List<String> jvmArgs) {
            this.extraJvmArgs.clear();
            if (jvmArgs != null) {
                this.extraJvmArgs.addAll(jvmArgs);
            }
            return this;
        }

        public Builder addJvmArg(String jvmArg) {
            this.extraJvmArgs.add(Objects.requireNonNull(jvmArg, "jvmArg must not be null"));
            return this;
        }

        public Builder extraAppArgs(List<String> appArgs) {
            this.extraAppArgs.clear();
            if (appArgs != null) {
                this.extraAppArgs.addAll(appArgs);
            }
            return this;
        }

        public Builder addAppArg(String appArg) {
            this.extraAppArgs.add(Objects.requireNonNull(appArg, "appArg must not be null"));
            return this;
        }

        public Builder readinessPath(String readinessPath) {
            this.readinessPath = readinessPath;
            return this;
        }

        public Builder shutdownPath(String shutdownPath) {
            this.shutdownPath = shutdownPath;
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

        public Builder gracefulShutdownTimeout(Duration gracefulShutdownTimeout) {
            this.gracefulShutdownTimeout = gracefulShutdownTimeout;
            return this;
        }

        public Builder logDirectory(Path logDirectory) {
            this.logDirectory = logDirectory;
            return this;
        }

        public Builder workingDirectory(Path workingDirectory) {
            this.workingDirectory = workingDirectory;
            return this;
        }

        public LaunchConfig build() {
            Path resolvedJava = javaExecutable != null ? javaExecutable : JavaExecutableResolver.resolveDefault();
            Path resolvedDbDir = dbDirectory != null
                    ? dbDirectory
                    : DatabaseDirectoryManager.allocateIsolatedDirectory(Path.of("build", "data"), dbEngine);
            return new LaunchConfig(
                    resolvedJava,
                    jarPath,
                    port,
                    dbEngine,
                    resolvedDbDir,
                    cleanDbDirectoryOnLaunch,
                    aotMode,
                    aotCacheFile,
                    aotConfigFile,
                    extraJvmArgs,
                    extraAppArgs,
                    readinessPath,
                    shutdownPath,
                    readinessTimeout,
                    pollInterval,
                    gracefulShutdownTimeout,
                    logDirectory,
                    workingDirectory
            );
        }
    }
}
