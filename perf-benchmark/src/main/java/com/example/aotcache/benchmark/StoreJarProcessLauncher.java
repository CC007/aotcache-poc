package com.example.aotcache.benchmark;

import static java.util.Objects.requireNonNull;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

/**
 * Default {@link TargetProcessLauncher} spawning a cold standalone {@code store-app.jar} JVM via
 * {@link ProcessBuilder}, passing {@code -XX:AOTMode=required} and {@code -XX:AOTCache=<file>}
 * when AOT cache mode is enabled.
 */
public final class StoreJarProcessLauncher implements TargetProcessLauncher {

    private static final long GRACEFUL_EXIT_WAIT_MILLIS = 3_000L;

    @Override
    public PreparedTarget prepare(BenchmarkConfig config, boolean aotCacheEnabled) throws IOException {
        requireNonNull(config, "config");
        if (config.storeAppJar() == null) {
            throw new IllegalArgumentException("BenchmarkConfig.storeAppJar must not be null");
        }
        if (aotCacheEnabled && config.aotCacheFile() == null) {
            throw new IllegalArgumentException("BenchmarkConfig.aotCacheFile must not be null when aotCacheEnabled=true");
        }

        var port = allocateEphemeralPort();
        var workDir = Files.createTempDirectory("aotcache-perf-run-");
        var dataDir = workDir.resolve("data");
        Files.createDirectories(dataDir);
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
                try {
                    var process = processBuilder.start();
                    return new OsProcessHandle(baseUri, process, logFile, workDir);
                } catch (IOException | RuntimeException ex) {
                    deleteRecursivelyQuietly(workDir);
                    throw ex;
                }
            }
        };
    }

    public static List<String> buildCommand(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            int port,
            Path dataDir
    ) {
        requireNonNull(config, "config");
        requireNonNull(dataDir, "dataDir");
        var storeAppJar = config.storeAppJar();
        if (storeAppJar == null) {
            throw new IllegalArgumentException("storeAppJar is required");
        }

        var cmd = new ArrayList<String>();
        cmd.add(config.javaExecutable().toAbsolutePath().toString());
        cmd.add("-Djava.awt.headless=true");
        if (aotCacheEnabled) {
            var aotCacheFile = config.aotCacheFile();
            if (aotCacheFile == null) {
                throw new IllegalArgumentException("aotCacheFile is required when aotCacheEnabled=true");
            }
            cmd.add("-XX:AOTMode=required");
            cmd.add("-XX:AOTCache=" + aotCacheFile.toAbsolutePath());
        }
        cmd.addAll(config.extraJvmArgs());
        cmd.add("-jar");
        cmd.add(storeAppJar.toAbsolutePath().toString());
        cmd.add("--server.address=127.0.0.1");
        cmd.add("--server.port=" + port);
        cmd.add("--store.data.dir=" + dataDir.toAbsolutePath());
        cmd.add("--management.endpoint.shutdown.access=unrestricted");
        cmd.add("--management.endpoint.shutdown.enabled=true");
        cmd.add("--management.endpoints.web.exposure.include=health,shutdown");
        return List.copyOf(cmd);
    }

    public static int allocateEphemeralPort() throws IOException {
        try (var socket = new ServerSocket(0)) {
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
            if (!Files.isRegularFile(logFile)) {
                return "";
            }
            try {
                var content = Files.readString(logFile, StandardCharsets.UTF_8);
                var maxTailChars = 4_000;
                if (content.length() <= maxTailChars) {
                    return content;
                }
                return "...(truncated)...\n" + content.substring(content.length() - maxTailChars);
            } catch (IOException ignored) {
                return "";
            }
        }

        @Override
        public void close() {
            try {
                if (process.isAlive()) {
                    var exitedGracefully = awaitGracefulExit(process);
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

        private static boolean awaitGracefulExit(Process target) {
            try {
                return target.waitFor(GRACEFUL_EXIT_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return false;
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

    private static void deleteRecursivelyQuietly(@Nullable Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Best-effort temporary directory cleanup on shutdown
                        }
                    });
        } catch (IOException ignored) {
            // Best-effort temporary directory cleanup on shutdown
        }
    }
}
