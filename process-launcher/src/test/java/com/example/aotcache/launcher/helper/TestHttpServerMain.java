package com.example.aotcache.launcher.helper;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Lightweight standalone Java 27 HTTP server packaged into a temporary executable JAR during unit tests
 * to verify process spawning, AOTCache flags, TTFR measurement, log capture, and graceful shutdown.
 */
public final class TestHttpServerMain {

    private TestHttpServerMain() {
    }

    public static void main(String[] args) throws Exception {
        long startupEpochMillis = System.currentTimeMillis();
        long startupNanos = System.nanoTime();

        int port = 0;
        String dbEngine = "h2";
        String dbDir = "";
        long startupDelayMs = 0L;
        int initial503Count = 0;
        boolean failOnStart = false;
        boolean enableActuatorShutdown = false;
        String shutdownMarkerPath = null;

        for (String arg : args) {
            if (arg.startsWith("--server.port=")) {
                port = Integer.parseInt(arg.substring("--server.port=".length()));
            } else if (arg.startsWith("--app.db.engine=")) {
                dbEngine = arg.substring("--app.db.engine=".length());
            } else if (arg.startsWith("--app.db.dir=")) {
                dbDir = arg.substring("--app.db.dir=".length());
            } else if (arg.startsWith("--test.delay.ms=")) {
                startupDelayMs = Long.parseLong(arg.substring("--test.delay.ms=".length()));
            } else if (arg.startsWith("--test.initial503=")) {
                initial503Count = Integer.parseInt(arg.substring("--test.initial503=".length()));
            } else if (arg.equals("--test.fail=true")) {
                failOnStart = true;
            } else if (arg.equals("--test.actuator.shutdown=true")) {
                enableActuatorShutdown = true;
            } else if (arg.startsWith("--test.shutdown.marker=")) {
                shutdownMarkerPath = arg.substring("--test.shutdown.marker=".length());
            }
        }

        System.out.println("TestHttpServerMain booting on port=" + port + " dbEngine=" + dbEngine);
        System.err.println("TestHttpServerMain diagnostic stderr line");

        if (failOnStart) {
            System.err.println("FATAL: Simulated startup failure before binding port " + port);
            System.exit(42);
            return;
        }

        if (!dbDir.isEmpty()) {
            Path dbPath = Path.of(dbDir);
            Files.createDirectories(dbPath);
            String dbFileName = "sqlite".equalsIgnoreCase(dbEngine) ? "store.db" : "store.mv.db";
            Files.writeString(dbPath.resolve(dbFileName), "seeded-" + dbEngine, StandardCharsets.UTF_8);
        }

        if (startupDelayMs > 0L) {
            Thread.sleep(startupDelayMs);
        }

        List<String> aotFlags = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(flag -> flag.contains("AOT"))
                .toList();

        final String finalDbEngine = dbEngine;
        final String finalDbDir = dbDir;
        final int failCount = initial503Count;
        final AtomicInteger healthHits = new AtomicInteger(0);
        final CountDownLatch stopLatch = new CountDownLatch(1);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/health", exchange -> {
            int hit = healthHits.incrementAndGet();
            if (hit <= failCount) {
                byte[] unavailable = "{\"status\":\"STARTING\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(503, unavailable.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(unavailable);
                }
                return;
            }

            String flagsJson = aotFlags.stream()
                    .map(f -> "\"" + escapeJson(f) + "\"")
                    .collect(Collectors.joining(","));
            String json = "{"
                    + "\"status\":\"UP\","
                    + "\"startupEpochMillis\":" + startupEpochMillis + ","
                    + "\"startupNanoTime\":" + startupNanos + ","
                    + "\"readyEpochMillis\":" + System.currentTimeMillis() + ","
                    + "\"databaseEngine\":\"" + escapeJson(finalDbEngine) + "\","
                    + "\"databaseFilePath\":\"" + escapeJson(finalDbDir) + "\","
                    + "\"javaVersion\":\"" + escapeJson(Runtime.version().toString()) + "\","
                    + "\"aotCacheActive\":" + (!aotFlags.isEmpty()) + ","
                    + "\"jvmAotArguments\":[" + flagsJson + "]"
                    + "}";
            byte[] payload = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });

        if (enableActuatorShutdown) {
            server.createContext("/actuator/shutdown", exchange -> {
                byte[] body = "{\"message\":\"Shutting down, bye...\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
                Thread.ofVirtual().start(() -> {
                    try {
                        Thread.sleep(30);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    stopLatch.countDown();
                    System.exit(0);
                });
            });
        }

        final String markerTarget = shutdownMarkerPath;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            if (markerTarget != null && !markerTarget.isBlank()) {
                try {
                    Files.writeString(Path.of(markerTarget), "graceful-exit-ok", StandardCharsets.UTF_8);
                } catch (IOException ignored) {
                }
            }
            stopLatch.countDown();
        }, "test-server-shutdown-hook"));

        server.start();
        System.out.println("TestHttpServerMain READY on port=" + port);
        stopLatch.await();
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
