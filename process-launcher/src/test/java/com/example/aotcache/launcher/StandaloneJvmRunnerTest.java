package com.example.aotcache.launcher;

import com.example.aotcache.launcher.helper.TestServerJarBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StandaloneJvmRunnerTest {

    private static Path helperJar;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void buildHelperServerJar(@TempDir Path sharedDir) throws IOException {
        helperJar = TestServerJarBuilder.buildHelperJar(sharedDir.resolve("test-http-server.jar"));
    }

    @Test
    void measuresTtfrParsesHealthMetadataCapturesLogsAndExecutesGracefulSigtermShutdown() throws IOException {
        Path dbDir = tempDir.resolve("db-h2");
        Files.createDirectories(dbDir);
        Path staleDbFile = Files.writeString(dbDir.resolve("stale.mv.db"), "old-data");
        assertThat(staleDbFile).exists();

        Path logDir = tempDir.resolve("logs");
        Path shutdownMarker = tempDir.resolve("sigterm-marker.txt");

        LaunchConfig config = LaunchConfig.builder()
                .jarPath(helperJar)
                .port(0) // ephemeral port
                .dbEngine(DatabaseEngine.H2)
                .dbDirectory(dbDir)
                .cleanDbDirectoryOnLaunch(true)
                .aotMode(AotMode.NONE)
                .logDirectory(logDir)
                .pollInterval(Duration.ofMillis(1))
                .readinessTimeout(Duration.ofSeconds(15))
                .extraAppArgs(List.of(
                        "--test.delay.ms=40",
                        "--test.initial503=2",
                        "--test.shutdown.marker=" + shutdownMarker
                ))
                .build();

        StandaloneJvmRunner runner = new StandaloneJvmRunner();
        TtfrMeasurement ttfr;
        Path stdoutLog;
        Path stderrLog;

        try (RunningJvmProcess running = runner.start(config)) {
            assertThat(running.isAlive()).isTrue();
            assertThat(running.port()).isBetween(1, 65535);
            assertThat(running.pid()).isPositive();

            // Pre-existing stale DB file was wiped before startup, and server seeded fresh H2 file
            assertThat(staleDbFile).doesNotExist();
            assertThat(dbDir.resolve("store.mv.db")).exists();

            ttfr = running.ttfr();
            assertThat(ttfr.ttfrNanos()).isGreaterThanOrEqualTo(Duration.ofMillis(40).toNanos());
            assertThat(ttfr.firstResponseNanoTime()).isGreaterThan(ttfr.startNanoTime());
            assertThat(ttfr.probeAttempts()).isGreaterThanOrEqualTo(3); // 2 x 503 + 1 x 200
            assertThat(ttfr.ttfrMillis()).isGreaterThanOrEqualTo(40.0);
            assertThat(ttfr.ttfrMicros()).isGreaterThanOrEqualTo(40_000.0);

            HealthMetadataResponse health = running.healthMetadata();
            assertThat(health.status()).isEqualTo("UP");
            assertThat(health.dbEngine()).isEqualTo("h2");
            assertThat(health.dbFilePath()).isEqualTo(dbDir.toAbsolutePath().normalize().toString());
            assertThat(health.startupEpochMillis()).isNotNull().isPositive();
            assertThat(health.startupNanos()).isNotNull();

            stdoutLog = running.stdoutLogFile();
            stderrLog = running.stderrLogFile();
        }

        // Verify graceful SIGTERM shutdown ran the JVM shutdown hook and flushed logs
        assertThat(shutdownMarker).exists();
        assertThat(Files.readString(shutdownMarker)).isEqualTo("graceful-exit-ok");
        assertThat(stdoutLog).exists();
        assertThat(stderrLog).exists();
        assertThat(Files.readString(stdoutLog)).contains("TestHttpServerMain READY");
        assertThat(Files.readString(stderrLog)).contains("diagnostic stderr line");
    }

    @Test
    void supportsActuatorHttpPostGracefulShutdown() {
        Path dbDir = tempDir.resolve("db-sqlite");
        Path logDir = tempDir.resolve("logs-actuator");
        Path shutdownMarker = tempDir.resolve("actuator-marker.txt");

        LaunchConfig config = LaunchConfig.builder()
                .jarPath(helperJar)
                .dbEngine(DatabaseEngine.SQLITE)
                .dbDirectory(dbDir)
                .aotMode(AotMode.NONE)
                .logDirectory(logDir)
                .extraAppArgs(List.of(
                        "--test.actuator.shutdown=true",
                        "--test.shutdown.marker=" + shutdownMarker
                ))
                .build();

        StandaloneJvmRunner runner = new StandaloneJvmRunner();
        RunningJvmProcess running = runner.start(config);
        assertThat(running.healthMetadata().dbEngine()).isEqualTo("sqlite");
        assertThat(dbDir.resolve("store.db")).exists();

        int exitCode = running.stopGracefully();
        assertThat(exitCode).isZero();
        assertThat(running.isAlive()).isFalse();
        assertThat(shutdownMarker).exists();
    }

    @Test
    void capturesProcessLogsAndFailsFastWhenProcessExitsBeforeReadiness() {
        LaunchConfig failingConfig = LaunchConfig.builder()
                .jarPath(helperJar)
                .dbDirectory(tempDir.resolve("db-fail"))
                .logDirectory(tempDir.resolve("logs-fail"))
                .readinessTimeout(Duration.ofSeconds(10))
                .extraAppArgs(List.of("--test.fail=true"))
                .build();

        StandaloneJvmRunner runner = new StandaloneJvmRunner();
        assertThatThrownBy(() -> runner.start(failingConfig))
                .isInstanceOf(ProcessLaunchException.class)
                .hasMessageContaining("exited prematurely with code 42")
                .hasMessageContaining("Simulated startup failure");
    }

    @Test
    void createsAndConsumesRealJava27ProjectLeydenAotCacheEndToEnd() throws IOException {
        Path aotFile = tempDir.resolve("aot/helper-server.aot");
        Path trainLogs = tempDir.resolve("logs-aot-train");
        Path useLogs = tempDir.resolve("logs-aot-use");

        assertThat(AotFlagResolver.probeSingleStepAotCacheOutputSupport(JavaExecutableResolver.resolveDefault()))
                .as("Java 27 toolchain should natively support single-step -XX:AOTCacheOutput")
                .isTrue();

        StandaloneJvmRunner runner = new StandaloneJvmRunner();

        // Step 1: Train and flush AOTCache via CREATE_CACHE
        LaunchConfig trainConfig = LaunchConfig.builder()
                .jarPath(helperJar)
                .dbEngine(DatabaseEngine.H2)
                .dbDirectory(tempDir.resolve("db-train"))
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotFile)
                .logDirectory(trainLogs)
                .build();

        try (RunningJvmProcess trainingRun = runner.start(trainConfig)) {
            assertThat(trainingRun.healthMetadata().status()).isEqualTo("UP");
            assertThat(trainingRun.healthMetadata().jvmAotFlags())
                    .anyMatch(flag -> flag.startsWith("-XX:AOTCacheOutput="));
        }

        assertThat(aotFile).exists().isRegularFile();
        assertThat(Files.size(aotFile)).isGreaterThan(0L);

        // Step 2: Boot a cold-start JVM consuming the generated .aot cache via USE_CACHE
        LaunchConfig useConfig = LaunchConfig.builder()
                .jarPath(helperJar)
                .dbEngine(DatabaseEngine.H2)
                .dbDirectory(tempDir.resolve("db-use"))
                .aotMode(AotMode.USE_CACHE)
                .aotCacheFile(aotFile)
                .logDirectory(useLogs)
                .build();

        try (RunningJvmProcess cachedRun = runner.start(useConfig)) {
            assertThat(cachedRun.healthMetadata().status()).isEqualTo("UP");
            assertThat(cachedRun.healthMetadata().jvmAotFlags())
                    .contains("-XX:AOTCache=" + aotFile.toAbsolutePath().normalize());
            assertThat(cachedRun.ttfr().ttfrNanos()).isPositive();
        }
    }

    @Test
    void twoStepAotFallbackCreatesCacheEndToEndOnJava27WhenForced() throws IOException {
        Path aotFile = tempDir.resolve("aot-fallback/helper-two-step.aot");
        Path aotConfFile = tempDir.resolve("aot-fallback/helper-two-step.aotconf");

        // Force the two-step (-XX:AOTMode=record + -XX:AOTMode=create) fallback path
        StandaloneJvmRunner fallbackRunner = new StandaloneJvmRunner(new AotFlagResolver(p -> false));

        LaunchConfig fallbackTrainConfig = LaunchConfig.builder()
                .jarPath(helperJar)
                .dbEngine(DatabaseEngine.SQLITE)
                .dbDirectory(tempDir.resolve("db-fallback"))
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotFile)
                .aotConfigFile(aotConfFile)
                .logDirectory(tempDir.resolve("logs-fallback"))
                .build();

        try (RunningJvmProcess fallbackRun = fallbackRunner.start(fallbackTrainConfig)) {
            assertThat(fallbackRun.commandPlan().twoStepFallback()).isTrue();
            assertThat(fallbackRun.healthMetadata().jvmAotFlags())
                    .contains("-XX:AOTMode=record");
        }

        assertThat(aotConfFile).exists();
        assertThat(aotFile).exists();
        assertThat(Files.size(aotFile)).isGreaterThan(0L);
    }
}
