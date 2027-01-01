package com.example.aotcache.integration;

import static com.example.aotcache.contract.ApiPaths.HEALTH;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Owns both child processes and the temporary database for one standalone test run. */
final class StandaloneStore implements AutoCloseable {
    private static final Pattern PORT = Pattern.compile("Tomcat started on port (\\d+)");
    private static final Duration PROBE_TIMEOUT = Duration.ofMillis(500);
    private static final int DIAGNOSTIC_LIMIT = 16_384;

    private final Path directory;
    private final Path setupLog;
    private final Path serverLog;
    private Process setup;
    private Process server;
    private URI baseUri;

    private StandaloneStore(Path parent) throws IOException {
        directory = Files.createTempDirectory(parent, "standalone-store-");
        setupLog = directory.resolve("setup.log");
        serverLog = directory.resolve("server.log");
    }

    static StandaloneStore start(Path parent, List<String> setupCommand, List<String> serverCommand,
            Duration setupTimeout, Duration startupTimeout) throws IOException, InterruptedException {
        var store = new StandaloneStore(parent);
        try {
            store.launch(setupCommand, serverCommand, setupTimeout, startupTimeout);
            return store;
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            try {
                store.close();
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    static List<String> jarCommand(String java, String jar) {
        return List.of(java, "-Dnet.bytebuddy.experimental=true", "-jar", jar);
    }

    URI baseUri() {
        if (baseUri == null) {
            throw new IllegalStateException("Server is not ready");
        }
        return baseUri;
    }

    Path directory() {
        return directory;
    }

    long serverPid() {
        var process = server;
        if (process == null) {
            throw new IllegalStateException("Server was not launched");
        }
        return process.pid();
    }

    private void launch(List<String> setupCommand, List<String> serverCommand,
            Duration setupTimeout, Duration startupTimeout) throws IOException, InterruptedException {
        var dbDir = directory.resolve("db");
        Files.createDirectory(dbDir);
        setup = process(setupCommand, setupLog, "--store.db.dir=" + dbDir);
        if (!setup.waitFor(setupTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
            throw failure("Database setup timed out", setupLog);
        }
        if (setup.exitValue() != 0) {
            throw failure("Database setup exited with code " + setup.exitValue(), setupLog);
        }
        server = process(serverCommand, serverLog, "--store.db.dir=" + dbDir,
                "--server.address=127.0.0.1", "--server.port=0");
        awaitReadiness(startupTimeout);
    }

    private static Process process(List<String> prefix, Path log, String... args) throws IOException {
        var command = new ArrayList<>(prefix);
        command.addAll(List.of(args));
        return new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private void awaitReadiness(Duration timeout) throws IOException, InterruptedException {
        var process = server;
        if (process == null) {
            throw new IllegalStateException("Server was not launched");
        }
        var deadline = System.nanoTime() + timeout.toNanos();
        URI discoveredUri = null;
        try (var client = HttpClient.newBuilder().connectTimeout(PROBE_TIMEOUT).build()) {
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) {
                    throw failure("Server exited with code " + process.exitValue(), serverLog);
                }
                if (discoveredUri == null) {
                    var matcher = PORT.matcher(readTail(serverLog));
                    if (matcher.find()) {
                        discoveredUri = URI.create("http://127.0.0.1:" + matcher.group(1));
                    }
                }
                var uri = discoveredUri;
                if (uri != null) {
                    var remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    var request = HttpRequest.newBuilder(uri.resolve(HEALTH))
                            .timeout(Duration.ofNanos(Math.min(PROBE_TIMEOUT.toNanos(), remaining)))
                            .GET().build();
                    try {
                        if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
                                && process.isAlive()) {
                            baseUri = uri;
                            return;
                        }
                    } catch (IOException ignored) {
                        // The server may not yet be accepting requests.
                    }
                }
                var remaining = deadline - System.nanoTime();
                if (remaining > 0) {
                    TimeUnit.NANOSECONDS.sleep(Math.min(TimeUnit.MILLISECONDS.toNanos(100), remaining));
                }
            }
        }
        throw failure("Server startup timed out", serverLog);
    }

    private static IOException failure(String message, Path log) throws IOException {
        return new IOException(message + "\nChild output:\n" + readTail(log));
    }

    private static String readTail(Path log) throws IOException {
        if (!Files.exists(log)) {
            return "";
        }
        try (var channel = Files.newByteChannel(log, StandardOpenOption.READ)) {
            var start = Math.max(0, channel.size() - DIAGNOSTIC_LIMIT);
            channel.position(start);
            var bytes = java.nio.ByteBuffer.allocate(DIAGNOSTIC_LIMIT);
            while (bytes.hasRemaining() && channel.read(bytes) > 0) {
                // Read at most the diagnostic limit, even if the child is still writing.
            }
            bytes.flip();
            return (start > 0 ? "... (truncated)\n" : "") + StandardCharsets.UTF_8.decode(bytes);
        }
    }

    @Override
    public void close() throws IOException {
        var interrupted = Thread.interrupted();
        IOException failure = null;
        try {
            try {
                interrupted |= stop(server);
            } catch (IOException ex) {
                interrupted |= Thread.interrupted();
                failure = ex;
            }
            try {
                interrupted |= stop(setup);
            } catch (IOException ex) {
                interrupted |= Thread.interrupted();
                if (failure == null) {
                    failure = ex;
                } else {
                    failure.addSuppressed(ex);
                }
            }
            try (var paths = Files.walk(directory)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            } catch (IOException ex) {
                if (failure == null) {
                    failure = ex;
                } else {
                    failure.addSuppressed(ex);
                }
            }
            if (failure != null) {
                throw failure;
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static boolean stop(Process process) throws IOException {
        if (process == null || !process.isAlive()) {
            return false;
        }
        var interrupted = false;
        process.destroy();
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (process.isAlive() && System.nanoTime() < deadline) {
            try {
                process.waitFor(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (process.isAlive()) {
            process.destroyForcibly();
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (process.isAlive() && System.nanoTime() < deadline) {
                try {
                    process.waitFor(100, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
        }
        if (process.isAlive()) {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("Could not terminate child process " + process.pid());
        }
        return interrupted;
    }
}
