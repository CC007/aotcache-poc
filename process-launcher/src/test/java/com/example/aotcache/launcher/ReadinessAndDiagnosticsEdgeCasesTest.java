package com.example.aotcache.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReadinessAndDiagnosticsEdgeCasesTest {

    @TempDir
    Path tempDir;

    @Test
    void readinessPollerEnforcesAbsoluteDeadlineWhenServerDelaysStatusOrTricklesBody() throws Exception {
        try (ServerSocket server = new ServerSocket()) {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            int port = server.getLocalPort();

            Thread responder = Thread.ofVirtual().start(() -> {
                while (!server.isClosed()) {
                    try (Socket client = server.accept()) {
                        consumeHttpRequestHeaders(client.getInputStream());
                        OutputStream out = client.getOutputStream();
                        // Sleep well past the 120ms deadline before sending HTTP 200 status/body
                        Thread.sleep(350);
                        byte[] resp = ("HTTP/1.1 200 OK\r\n"
                                + "Content-Type: application/json\r\n"
                                + "Content-Length: 15\r\n\r\n"
                                + "{\"status\":\"UP\"}").getBytes(StandardCharsets.US_ASCII);
                        out.write(resp);
                        out.flush();
                    } catch (Exception ignored) {
                        break;
                    }
                }
            });

            long t0 = System.nanoTime();
            assertThatThrownBy(() -> ReadinessPoller.awaitFirstHttp200(
                    port,
                    "/api/health",
                    t0,
                    Duration.ofMillis(120),
                    Duration.ofMillis(5),
                    null,
                    null
            ))
                    .isInstanceOf(ProcessLaunchException.class)
                    .hasMessageContaining("Timed out after 120 ms");

            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
            assertThat(elapsedMs).isLessThan(300L);
            responder.interrupt();
        }
    }

    @Test
    void readinessPollerRejectsTricklingBodyThatExceedsDeadline() throws Exception {
        try (ServerSocket server = new ServerSocket()) {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            int port = server.getLocalPort();

            Thread trickler = Thread.ofVirtual().start(() -> {
                try (Socket client = server.accept()) {
                    consumeHttpRequestHeaders(client.getInputStream());
                    OutputStream out = client.getOutputStream();
                    byte[] headers = ("HTTP/1.1 200 OK\r\n"
                            + "Content-Type: application/json\r\n"
                            + "Content-Length: 64\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
                    out.write(headers);
                    out.flush();
                    // Trickle 1 byte every 50ms so individual socket reads succeed if fixed timeout were used,
                    // while exceeding the 140ms overall readiness deadline.
                    for (int i = 0; i < 10; i++) {
                        Thread.sleep(50);
                        out.write(' ');
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            });

            long t0 = System.nanoTime();
            assertThatThrownBy(() -> ReadinessPoller.awaitFirstHttp200(
                    port,
                    "/api/health",
                    t0,
                    Duration.ofMillis(140),
                    Duration.ofMillis(5),
                    null,
                    null
            ))
                    .isInstanceOf(ProcessLaunchException.class)
                    .hasMessageContaining("Timed out after 140 ms");

            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
            assertThat(elapsedMs).isLessThan(400L);
            trickler.interrupt();
        }
    }

    @Test
    void readinessPollerMeasuresTtfrAtHttp200StatusArrivalExcludingDelayedBody() throws Exception {
        try (ServerSocket server = new ServerSocket()) {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            int port = server.getLocalPort();

            String payload = "{\"status\":\"UP\",\"databaseEngine\":\"h2\",\"jvmAotArguments\":[\"-XX:AOTCache=x.aot\"]}";
            byte[] bodyBytes = payload.getBytes(StandardCharsets.UTF_8);

            Thread responder = Thread.ofVirtual().start(() -> {
                try (Socket client = server.accept()) {
                    consumeHttpRequestHeaders(client.getInputStream());
                    OutputStream out = client.getOutputStream();
                    byte[] statusAndHeaders = ("HTTP/1.1 200 OK\r\n"
                            + "Content-Type: application/json\r\n"
                            + "Content-Length: " + bodyBytes.length + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII);
                    // Send HTTP 200 status immediately, then pause 220ms before sending body
                    out.write(statusAndHeaders);
                    out.flush();
                    Thread.sleep(220);
                    out.write(bodyBytes);
                    out.flush();
                } catch (Exception ignored) {
                }
            });

            long t0 = System.nanoTime();
            TtfrMeasurement measurement = ReadinessPoller.awaitFirstHttp200(
                    port,
                    "/api/health",
                    t0,
                    Duration.ofSeconds(3),
                    Duration.ofMillis(1),
                    null,
                    null
            );
            long totalWallMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

            // Total wall clock included the 220ms body delay, while TTFR captured status arrival well before 180ms
            assertThat(totalWallMillis).isGreaterThanOrEqualTo(200L);
            assertThat(measurement.ttfrMillis()).isLessThan(180.0);
            assertThat(measurement.healthMetadata().dbEngine()).isEqualTo("h2");
            assertThat(measurement.healthMetadata().jvmAotFlags()).containsExactly("-XX:AOTCache=x.aot");
            responder.join(1_000);
        }
    }

    @Test
    void processOutputCollectorKeepsDrainingRingBufferAndExposesErrorWhenLogPersistenceFails() throws Exception {
        // Create a regular file where logDirectory is expected so createDirectories / file open fails
        Path blockingRegularFile = Files.writeString(tempDir.resolve("not-a-directory"), "file");

        Process proc = new ProcessBuilder(
                "/bin/sh",
                "-c",
                "echo 'out-line-1'; echo 'out-line-2'; echo 'err-line-1' >&2"
        ).start();

        try (ProcessOutputCollector collector = new ProcessOutputCollector(proc, blockingRegularFile, "broken-log")) {
            assertThat(proc.waitFor(5, TimeUnit.SECONDS)).isTrue();
            collector.awaitDrain(Duration.ofSeconds(2));

            assertThat(collector.persistenceFailure()).isPresent();
            assertThat(collector.recentStdoutLines()).containsExactly("out-line-1", "out-line-2");
            assertThat(collector.recentStderrLines()).containsExactly("err-line-1");
            assertThat(collector.formatDiagnostics())
                    .contains("logPersistenceError=")
                    .contains("out-line-2")
                    .contains("err-line-1");
        }
    }

    @Test
    void concurrentStopGracefullyCallersBlockUntilCompletionAndReceiveRealExitCode() throws Exception {
        // Spawn a shell process that traps TERM and sleeps 250ms before exiting cleanly with 0
        Process slowStopProc = new ProcessBuilder(
                "/bin/sh",
                "-c",
                "trap 'sleep 0.25; exit 0' TERM; while true; do sleep 0.05; done"
        ).start();

        Path dbDir = Files.createDirectories(tempDir.resolve("db"));
        Path logDir = Files.createDirectories(tempDir.resolve("logs"));
        Path fakeJar = Files.writeString(tempDir.resolve("fake.jar"), "jar");

        LaunchConfig config = LaunchConfig.builder()
                .javaExecutable(JavaExecutableResolver.resolveDefault())
                .jarPath(fakeJar)
                .port(19999)
                .dbDirectory(dbDir)
                .aotMode(AotMode.NONE)
                .logDirectory(logDir)
                .gracefulShutdownTimeout(Duration.ofSeconds(5))
                .build();

        AotCommandPlan plan = new AotCommandPlan(AotMode.NONE, false, List.of("sh"), List.of());
        ProcessOutputCollector collector = new ProcessOutputCollector(slowStopProc, logDir, "concurrent-stop");
        TtfrMeasurement ttfr = new TtfrMeasurement(
                100L, 200L, 100L, 1, "{\"status\":\"UP\"}",
                new HealthMetadataResponse("UP", null, null, null, null, List.of())
        );

        RunningJvmProcess running = new RunningJvmProcess(config, plan, slowStopProc, collector, ttfr);

        CountDownLatch startGate = new CountDownLatch(1);
        AtomicBoolean aliveWhenSecondReturned = new AtomicBoolean(true);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = pool.submit(() -> {
                startGate.await();
                return running.stopGracefully();
            });
            Future<Integer> second = pool.submit(() -> {
                startGate.await();
                Thread.sleep(30); // Enter while first caller is actively awaiting process exit
                int code = running.stopGracefully();
                aliveWhenSecondReturned.set(running.isAlive());
                return code;
            });

            startGate.countDown();
            int code1 = first.get(10, TimeUnit.SECONDS);
            int code2 = second.get(10, TimeUnit.SECONDS);

            assertThat(code1).isZero();
            assertThat(code2).isZero();
            assertThat(aliveWhenSecondReturned.get()).isFalse();
        }
    }

    @Test
    void interruptedTwoStepCacheAssemblyTerminatesChildAssemblyProcess() throws Exception {
        Path pidFile = tempDir.resolve("assembly.pid");
        Path sleepScript = tempDir.resolve("hanging-assembly.sh");
        Files.writeString(
                sleepScript,
                "#!/usr/bin/env sh\necho $$ > \"" + pidFile + "\"\nsleep 30\n",
                StandardCharsets.UTF_8
        );
        sleepScript.toFile().setExecutable(true);

        Process alreadyExitedPrimary = new ProcessBuilder("/bin/sh", "-c", "exit 0").start();
        assertThat(alreadyExitedPrimary.waitFor(5, TimeUnit.SECONDS)).isTrue();

        Path aotFile = tempDir.resolve("out.aot");
        Path aotConf = Files.writeString(tempDir.resolve("out.aotconf"), "recorded-conf");
        Path logDir = Files.createDirectories(tempDir.resolve("logs-assembly"));
        Path dbDir = Files.createDirectories(tempDir.resolve("db-assembly"));
        Path fakeJar = Files.writeString(tempDir.resolve("fake.jar"), "jar");

        LaunchConfig config = LaunchConfig.builder()
                .javaExecutable(JavaExecutableResolver.resolveDefault())
                .jarPath(fakeJar)
                .port(19998)
                .dbDirectory(dbDir)
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotFile)
                .aotConfigFile(aotConf)
                .logDirectory(logDir)
                .build();

        AotCommandPlan plan = new AotCommandPlan(
                AotMode.CREATE_CACHE,
                true,
                List.of("sh"),
                List.of(sleepScript.toString())
        );
        ProcessOutputCollector collector = new ProcessOutputCollector(alreadyExitedPrimary, logDir, "primary");
        TtfrMeasurement ttfr = new TtfrMeasurement(
                100L, 200L, 100L, 1, "{\"status\":\"UP\"}",
                new HealthMetadataResponse("UP", null, null, null, null, List.of())
        );

        RunningJvmProcess running = new RunningJvmProcess(config, plan, alreadyExitedPrimary, collector, ttfr);

        AtomicBoolean interruptedFlagPreserved = new AtomicBoolean(false);
        Thread shutdownCaller = new Thread(() -> {
            assertThatThrownBy(running::stopGracefully)
                    .isInstanceOf(ProcessLaunchException.class)
                    .hasMessageContaining("Interrupted during two-step AOTCache creation");
            interruptedFlagPreserved.set(Thread.currentThread().isInterrupted());
        });
        shutdownCaller.start();

        // Wait for child assembly process to write its PID, then interrupt the shutdown caller
        long waitDeadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!Files.exists(pidFile) && System.nanoTime() < waitDeadline) {
            Thread.sleep(15);
        }
        assertThat(pidFile).exists();
        long childPid = Long.parseLong(Files.readString(pidFile).trim());

        shutdownCaller.interrupt();
        shutdownCaller.join(10_000);

        assertThat(interruptedFlagPreserved.get()).isTrue();
        Optional<ProcessHandle> handle = ProcessHandle.of(childPid);
        assertThat(handle.map(ProcessHandle::isAlive).orElse(false))
                .as("Child two-step cache assembly process must be terminated on interruption")
                .isFalse();
    }

    private static void consumeHttpRequestHeaders(InputStream in) throws IOException {
        int state = 0;
        int b;
        while ((b = in.read()) != -1) {
            if ((state == 0 || state == 2) && b == '\r') {
                state++;
            } else if ((state == 1 || state == 3) && b == '\n') {
                state++;
                if (state == 4) {
                    return;
                }
            } else {
                state = 0;
            }
        }
    }
}
