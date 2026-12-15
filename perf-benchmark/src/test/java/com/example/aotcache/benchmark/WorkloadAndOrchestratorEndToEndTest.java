package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.helper.StubStoreServerMain;
import com.example.aotcache.contract.BranchDistributionSpec;
import com.example.aotcache.contract.DatabaseEngine;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.launcher.AotMode;
import com.example.aotcache.launcher.LaunchConfig;
import com.example.aotcache.launcher.RunningJvmProcess;
import com.example.aotcache.launcher.StandaloneJvmRunner;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkloadAndOrchestratorEndToEndTest {

    @TempDir
    Path tempDir;

    @Test
    void deterministicWorkloadClientHitsBranchesMatchingDistributionAgainstEmbeddedHttpServer() throws Exception {
        HttpServer embedded = StubStoreServerMain.startEmbeddedStub(
                0, "h2", tempDir.toString(), System.currentTimeMillis(), System.nanoTime()
        );
        try {
            URI baseUri = URI.create("http://127.0.0.1:" + embedded.getAddress().getPort());
            WorkloadClient client = new WorkloadClient();

            long seed = 20_270_415L;
            int requests = 350;

            WorkloadClient.WorkloadRunTelemetry run1 =
                    client.executeWorkload(baseUri, "Run-1", requests, seed);
            WorkloadClient.WorkloadRunTelemetry run2 =
                    client.executeWorkload(baseUri, "Run-2", requests, seed);

            // Identical seed must produce identical branch sequence
            assertThat(run1.branchPlan()).hasSize(requests).isEqualTo(run2.branchPlan());
            assertThat(run1.samples()).hasSize(requests);
            assertThat(run2.samples()).hasSize(requests);

            Map<ExecutionBranch, Long> observedCounts = new EnumMap<>(ExecutionBranch.class);
            for (int i = 0; i < requests; i++) {
                RequestSample s1 = run1.samples().get(i);
                RequestSample s2 = run2.samples().get(i);
                assertThat(s1.sequenceIndex()).isEqualTo(i + 1);
                assertThat(s1.targetBranch()).isEqualTo(s2.targetBranch());
                assertThat(s1.observedBranch()).isEqualTo(s1.targetBranch());
                assertThat(s1.httpStatus()).isEqualTo(s1.targetBranch().expectedHttpStatus());
                assertThat(s1.latencyNanos()).isPositive();
                observedCounts.merge(s1.observedBranch(), 1L, Long::sum);
            }

            // Validate statistical alignment with BranchDistributionSpec
            BranchDistributionSpec.ValidationResult validation =
                    BranchDistributionSpec.validateObservedCounts(
                            observedCounts,
                            4.5,
                            0.04,
                            4.5,
                            false
                    );
            assertThat(validation.passed())
                    .as("Violations: %s", validation.violations())
                    .isTrue();
        } finally {
            embedded.stop(0);
        }
    }

    @Test
    void benchmarkOrchestratorExecutesRealColdStartCompareModeAndExportsAllReports() throws Exception {
        Path stubJar = StubStoreServerMain.buildRunnableStubJar(tempDir.resolve("stub-store.jar"));
        Path aotCacheFile = tempDir.resolve("aot/stub-store-sqlite.aot");

        // Train a real Java 27 AOTCache file against the stub JAR so compare mode runs both NONE and USE_CACHE
        StandaloneJvmRunner runner = new StandaloneJvmRunner();
        LaunchConfig trainCfg = LaunchConfig.builder()
                .jarPath(stubJar)
                .dbEngine(com.example.aotcache.launcher.DatabaseEngine.SQLITE)
                .dbDirectory(tempDir.resolve("train-db"))
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotCacheFile)
                .logDirectory(tempDir.resolve("train-logs"))
                .build();

        try (RunningJvmProcess trainProc = runner.start(trainCfg)) {
            WorkloadClient trainer = new WorkloadClient();
            trainer.executeWorkload(trainProc.baseUri(), "AOT-Train", 20, 77L);
        }
        assertThat(aotCacheFile).exists().isRegularFile();
        assertThat(Files.size(aotCacheFile)).isGreaterThan(0L);

        // Now execute BenchmarkOrchestrator in COMPARE mode (AOTCache OFF + AOTCache ON)
        Path reportDir = tempDir.resolve("perf-reports");
        BenchmarkConfig benchCfg = BenchmarkConfig.builder()
                .jarPath(stubJar)
                .aotMode(BenchmarkAotMode.COMPARE)
                .aotCacheFile(aotCacheFile)
                .dbEngine(DatabaseEngine.SQLITE)
                .requestCount(30)
                .seed(123_456L)
                .outputDir(reportDir)
                .workDir(tempDir.resolve("bench-work"))
                .build();

        BenchmarkOrchestrator orchestrator = new BenchmarkOrchestrator();
        BenchmarkOrchestrator.OrchestrationOutcome outcome = orchestrator.runAndExport(benchCfg);

        BenchmarkSuiteResult suite = outcome.suiteResult();
        assertThat(suite.isComparison()).isTrue();
        assertThat(suite.runs()).hasSize(2);

        SingleRunResult offRun = suite.baselineRun().orElseThrow();
        SingleRunResult onRun = suite.cachedRun().orElseThrow();

        assertThat(offRun.runLabel()).isEqualTo("AOTCache OFF");
        assertThat(offRun.aotCacheEnabled()).isFalse();
        assertThat(offRun.ttfrMillis()).isPositive();
        assertThat(offRun.samples()).hasSize(30);

        assertThat(onRun.runLabel()).isEqualTo("AOTCache ON");
        assertThat(onRun.aotCacheEnabled()).isTrue();
        assertThat(onRun.ttfrMillis()).isPositive();
        assertThat(onRun.jvmAotFlags()).anyMatch(f -> f.contains("-XX:AOTCache="));
        assertThat(onRun.samples()).hasSize(30);

        // Verify identical deterministic branch sequence across OFF and ON runs
        List<ExecutionBranch> offBranches = offRun.samples().stream().map(RequestSample::targetBranch).toList();
        List<ExecutionBranch> onBranches = onRun.samples().stream().map(RequestSample::targetBranch).toList();
        assertThat(offBranches).isEqualTo(onBranches);

        // Verify all 4 output artifacts exist and are valid
        BenchmarkSuiteResult.GeneratedArtifacts artifacts = outcome.artifacts();
        assertThat(artifacts.metricsCsv()).exists().isRegularFile();
        assertThat(Files.readAllLines(artifacts.metricsCsv())).hasSize(1 + 60);

        assertThat(artifacts.summaryJson()).exists().isRegularFile();
        assertThat(Files.readString(artifacts.summaryJson()))
                .contains("\"aotMode\" : \"compare\"")
                .contains("\"dbEngine\" : \"sqlite\"");

        assertThat(artifacts.htmlReport()).exists().isRegularFile();
        assertThat(Files.readString(artifacts.htmlReport()))
                .contains("<svg")
                .contains("AOTCache OFF")
                .contains("AOTCache ON");

        assertThat(artifacts.pngChart()).exists().isRegularFile();
        BufferedImage chartImg = ImageIO.read(artifacts.pngChart().toFile());
        assertThat(chartImg).isNotNull();
        assertThat(chartImg.getWidth()).isEqualTo(PngLatencyChartGenerator.DEFAULT_WIDTH);
        assertThat(chartImg.getHeight()).isEqualTo(PngLatencyChartGenerator.DEFAULT_HEIGHT);

        String consoleSummary = BenchmarkOrchestrator.formatConsoleSummary(outcome);
        assertThat(consoleSummary)
                .contains("AOTCache OFF")
                .contains("AOTCache ON")
                .contains("latency-report.html")
                .contains("latency-graph.png");
    }
}
