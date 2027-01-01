package com.example.aotcache.benchmark;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static java.util.Objects.requireNonNull;

/**
 * Default {@link TargetProcessLauncher} spawning a cold standalone {@code store-app.jar} JVM via
 * {@link ProcessBuilder}, passing {@code -XX:AOTMode=required} and {@code -XX:AOTCache=<file>}
 * when AOT cache mode is enabled.
 */
public final class StoreJarProcessLauncher implements TargetProcessLauncher {

    private static final long GRACEFUL_EXIT_WAIT_MILLIS = 3_000L;

    private static final Duration DEFAULT_SETUP_TIMEOUT = Duration.ofSeconds(60);
    private final Path setupJar;
    private final Duration setupTimeout;
    private final Path trialRoot;

    public StoreJarProcessLauncher() {
        this(requiredSetupJar(), DEFAULT_SETUP_TIMEOUT, Path.of(System.getProperty("java.io.tmpdir")));
    }

    StoreJarProcessLauncher(Path setupJar, Duration setupTimeout, Path trialRoot) {
        this.setupJar = requireNonNull(setupJar, "setupJar").toAbsolutePath().normalize();
        this.setupTimeout = requireNonNull(setupTimeout, "setupTimeout");
        this.trialRoot = requireNonNull(trialRoot, "trialRoot");
        if (setupTimeout.isNegative() || setupTimeout.isZero()) {
            throw new IllegalArgumentException("setupTimeout must be positive");
        }
    }

    private static Path requiredSetupJar() {
        var value = System.getProperty("store.db.setup.jar");
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required system property -Dstore.db.setup.jar");
        }
        var path = Path.of(value).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("store.db.setup.jar does not exist or is not a file: " + path);
        }
        return path;
    }

    @Override
    public PreparedTarget prepare(BenchmarkConfig config, boolean aotCacheEnabled) throws IOException, InterruptedException {
        requireNonNull(config, "config");
        if (config.storeAppJar() == null) {
            throw new IllegalArgumentException("BenchmarkConfig.storeAppJar must not be null");
        }
        if (aotCacheEnabled && config.aotCacheFile() == null) {
            throw new IllegalArgumentException("BenchmarkConfig.aotCacheFile must not be null when aotCacheEnabled=true");
        }

        var port = allocateEphemeralPort();
        var workDir = Files.createTempDirectory(trialRoot, "aotcache-perf-run-").toRealPath();
        try {
            var dataDir = workDir.resolve("data");
            Files.createDirectories(dataDir);
            runSetup(config, workDir, dataDir);
            var logFile = workDir.resolve("store-app.log");
            var command = buildCommand(config, aotCacheEnabled, port, dataDir);
            var baseUri = URI.create("http://127.0.0.1:" + port);
            var processBuilder = new ProcessBuilder(command)
                    .directory(workDir.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()));

            return new PreparedTarget() {
                @Override
                public URI baseUri() {
                    return baseUri;
                }

                @Override
                public TargetProcessHandle start() throws IOException {
                    var process = processBuilder.start();
                    return new OsProcessHandle(baseUri, process, logFile, workDir);
                }

                @Override
                public void close() {
                    deleteRecursivelyQuietly(workDir);
                }
            };
        } catch (IOException | InterruptedException | RuntimeException ex) {
            deleteRecursivelyQuietly(workDir);
            throw ex;
        }
    }

    private void runSetup(BenchmarkConfig config, Path workDir, Path dataDir) throws IOException, InterruptedException {
        var logFile = workDir.resolve("setup.log");
        var process = new ProcessBuilder(
                config.javaExecutable().toAbsolutePath().toString(), "-jar", setupJar.toString(),
                "--store.db.dir=" + dataDir)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile())
                .start();
        try {
            if (!process.waitFor(setupTimeout.toNanos(), TimeUnit.NANOSECONDS)) {
                OsProcessHandle.destroyTreeForcibly(process);
                throw new IOException("Database setup timed out after " + setupTimeout + ":\n" + readDiagnostics(logFile));
            }
            if (process.exitValue() != 0) {
                throw new IOException("Database setup failed with exit code " + process.exitValue() + ":\n" + readDiagnostics(logFile));
            }
        } finally {
            if (process.isAlive()) {
                OsProcessHandle.destroyTreeForcibly(process);
            }
        }
    }

    public static List<String> buildCommand(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            int port,
            Path dataDir
    ) {
        requireNonNull(config, "config");
        requireNonNull(dataDir, "dataDir");

        List<String> cmd = new ArrayList<>();
        cmd.add(config.javaExecutable().toAbsolutePath().toString());
        cmd.add("-Djava.awt.headless=true");
        if (aotCacheEnabled) {
            if (config.aotCacheFile() == null) {
                throw new IllegalArgumentException("aotCacheFile is required when aotCacheEnabled=true");
            }
            cmd.add("-XX:AOTMode=required");
            cmd.add("-XX:AOTCache=" + config.aotCacheFile().toAbsolutePath());
        }
        cmd.addAll(config.extraJvmArgs());
        cmd.add("-jar");
        cmd.add(config.storeAppJar().toAbsolutePath().toString());
        cmd.add("--server.address=127.0.0.1");
        cmd.add("--server.port=" + port);
        cmd.add("--store.db.dir=" + dataDir.toAbsolutePath());
        cmd.add("--management.endpoint.shutdown.access=unrestricted");
        cmd.add("--management.endpoint.shutdown.enabled=true");
        cmd.add("--management.endpoints.web.exposure.include=health,shutdown");
        return List.copyOf(cmd);
    }

    public static int allocateEphemeralPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    private static final class OsProcessHandle implements TargetProcessHandle {

        private final URI baseUri;
        private final Process process;
        private final Path logFile;
        private final Path workDir;

        private OsProcessHandle(URI baseUri, Process process, Path logFile, Path workDir) {
            this.baseUri = baseUri;
            this.process = process;
            this.logFile = logFile;
            this.workDir = workDir;
        }

        @Override
        public URI baseUri() {
            return baseUri;
        }

        @Override
        public boolean isAlive() {
            return process.isAlive();
        }

        @Override
        public String diagnostics() {
            return readDiagnostics(logFile);
        }

        @Override
        public void close() {
            try {
                if (process.isAlive()) {
                    boolean exitedGracefully = false;
                    try {
                        exitedGracefully = process.waitFor(GRACEFUL_EXIT_WAIT_MILLIS, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                    if (!exitedGracefully && process.isAlive()) {
                        process.destroy();
                        try {
                            if (!process.waitFor(1_000L, TimeUnit.MILLISECONDS)) {
                                destroyTreeForcibly(process);
                            }
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            destroyTreeForcibly(process);
                        }
                    }
                }
            } finally {
                if (process.isAlive()) {
                    destroyTreeForcibly(process);
                }
                deleteRecursivelyQuietly(workDir);
            }
        }

        private static void destroyTreeForcibly(Process root) {
            root.descendants().forEach(ProcessHandle::destroyForcibly);
            root.destroyForcibly();
            try {
                root.waitFor(2_000L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static String readDiagnostics(Path logFile) {
        try (var file = new java.io.RandomAccessFile(logFile.toFile(), "r")) {
            var size = file.length();
            var tailSize = (int) Math.min(size, 4_000);
            var tail = new byte[tailSize];
            file.seek(size - tailSize);
            file.readFully(tail);
            return (size > tailSize ? "...(truncated)...\n" : "") + new String(tail, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "(diagnostics unavailable)";
        }
    }

    private static void deleteRecursivelyQuietly(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }
}
