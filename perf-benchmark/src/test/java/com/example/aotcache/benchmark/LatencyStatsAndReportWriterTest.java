package com.example.aotcache.benchmark;

import com.example.aotcache.contract.DatabaseEngine;
import com.example.aotcache.contract.ExecutionBranch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LatencyStatsAndReportWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void calculatesExactPercentilesThroughputAndBranchCounts() {
        List<RequestSample> samples = new ArrayList<>();
        // 10 samples with latencies 1.0 ms .. 10.0 ms
        ExecutionBranch[] branches = {
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                ExecutionBranch.CATALOG_FILTERED_SORTED,
                ExecutionBranch.PRODUCT_DETAIL_ACTIVE,
                ExecutionBranch.QUOTE_STANDARD,
                ExecutionBranch.QUOTE_PROMO_REJECTED,
                ExecutionBranch.INVENTORY_IN_STOCK,
                ExecutionBranch.RESERVE_OUT_OF_STOCK,
                ExecutionBranch.ORDER_CREATED_STANDARD,
                ExecutionBranch.PRODUCT_NOT_FOUND
        };
        int[] statuses = {200, 200, 200, 200, 200, 422, 200, 409, 201, 404};

        for (int i = 0; i < 10; i++) {
            long latencyNanos = (i + 1L) * 1_000_000L;
            samples.add(RequestSample.ofNanos(
                    "AOTCache OFF",
                    i + 1,
                    branches[i].httpMethod(),
                    "/api/test/" + (i + 1),
                    branches[i],
                    branches[i],
                    statuses[i],
                    latencyNanos
            ));
        }

        long ttfrNanos = 420_500_000L; // 420.5 ms
        long workloadElapsedNanos = 100_000_000L; // 0.1s -> 100 req/s

        LatencyStats stats = LatencyStatsCalculator.calculate(ttfrNanos, workloadElapsedNanos, samples);

        assertThat(stats.ttfrMillis()).isCloseTo(420.5, within(0.001));
        assertThat(stats.ttfrMicros()).isCloseTo(420_500.0, within(0.01));
        assertThat(stats.sampleCount()).isEqualTo(10);
        assertThat(stats.minMillis()).isCloseTo(1.0, within(0.0001));
        assertThat(stats.maxMillis()).isCloseTo(10.0, within(0.0001));
        assertThat(stats.meanMillis()).isCloseTo(5.5, within(0.0001));
        assertThat(stats.p50Millis()).isCloseTo(5.5, within(0.0001));
        assertThat(stats.p90Millis()).isCloseTo(9.1, within(0.0001));
        assertThat(stats.p95Millis()).isCloseTo(9.55, within(0.0001));
        assertThat(stats.p99Millis()).isCloseTo(9.91, within(0.0001));
        assertThat(stats.throughputRequestsPerSec()).isCloseTo(100.0, within(0.01));

        assertThat(stats.branchCounts().get(ExecutionBranch.CATALOG_FAST_HOT_LIST)).isEqualTo(2L);
        assertThat(stats.branchCounts().get(ExecutionBranch.ORDER_CREATED_STANDARD)).isEqualTo(1L);
        assertThat(stats.branchCounts().get(ExecutionBranch.ORDER_NOT_FOUND)).isZero();

        assertThat(stats.httpStatusCounts().get(200)).isEqualTo(6L);
        assertThat(stats.httpStatusCounts().get(201)).isEqualTo(1L);
        assertThat(stats.httpStatusCounts().get(404)).isEqualTo(1L);
        assertThat(stats.httpStatusCounts().get(409)).isEqualTo(1L);
        assertThat(stats.httpStatusCounts().get(422)).isEqualTo(1L);
    }

    @Test
    void computesTrailingMovingAverageAndComparisonDeltas() {
        List<RequestSample> offSamples = List.of(
                RequestSample.ofNanos("AOTCache OFF", 1, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 12_000_000L),
                RequestSample.ofNanos("AOTCache OFF", 2, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 6_000_000L),
                RequestSample.ofNanos("AOTCache OFF", 3, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 3_000_000L)
        );
        double[] ma = LatencyStatsCalculator.trailingMovingAverage(offSamples, 2);
        assertThat(ma).hasSize(3);
        assertThat(ma[0]).isCloseTo(12.0, within(0.001));
        assertThat(ma[1]).isCloseTo(9.0, within(0.001));
        assertThat(ma[2]).isCloseTo(4.5, within(0.001));

        LatencyStats offStats = LatencyStatsCalculator.calculate(1_000_000_000L, 50_000_000L, offSamples);
        List<RequestSample> onSamples = List.of(
                RequestSample.ofNanos("AOTCache ON", 1, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 4_000_000L),
                RequestSample.ofNanos("AOTCache ON", 2, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 3_000_000L),
                RequestSample.ofNanos("AOTCache ON", 3, "GET", "/api/products",
                        ExecutionBranch.CATALOG_FAST_HOT_LIST, ExecutionBranch.CATALOG_FAST_HOT_LIST, 200, 2_000_000L)
        );
        LatencyStats onStats = LatencyStatsCalculator.calculate(400_000_000L, 25_000_000L, onSamples);

        ComparisonSummary cmp = ComparisonSummary.compute(offStats, onStats);
        assertThat(cmp.baselineTtfrMillis()).isCloseTo(1000.0, within(0.01));
        assertThat(cmp.cachedTtfrMillis()).isCloseTo(400.0, within(0.01));
        assertThat(cmp.ttfrDeltaMillis()).isCloseTo(600.0, within(0.01));
        assertThat(cmp.ttfrReductionPercent()).isCloseTo(60.0, within(0.01));
        assertThat(cmp.ttfrSpeedupFactor()).isCloseTo(2.5, within(0.01));
        assertThat(cmp.throughputGainPercent()).isCloseTo(100.0, within(0.01));
    }

    @Test
    void writesMachineReadableMetricsCsvAndSummaryJson() throws Exception {
        BenchmarkSuiteResult suite = SampleFixtures.buildCompareSuite(DatabaseEngine.SQLITE, 25);
        BenchmarkReportWriter writer = new BenchmarkReportWriter();

        Path csvFile = writer.writeMetricsCsv(suite, tempDir);
        Path jsonFile = writer.writeSummaryJson(suite, tempDir);

        assertThat(csvFile).exists().isRegularFile();
        List<String> lines = Files.readAllLines(csvFile);
        // 1 header + 2 runs * 25 samples = 51 lines
        assertThat(lines).hasSize(51);
        assertThat(lines.getFirst()).isEqualTo(
                "runLabel,aotCacheEnabled,dbEngine,sequenceIndex,httpMethod,endpoint,branch,targetBranch,status,latencyMicros,latencyMs");
        assertThat(lines.get(1)).startsWith("AOTCache OFF,false,sqlite,1,");
        assertThat(lines.get(26)).startsWith("AOTCache ON,true,sqlite,1,");

        assertThat(jsonFile).exists().isRegularFile();
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(jsonFile.toFile());
        assertThat(root.get("aotMode").asText()).isEqualTo("compare");
        assertThat(root.get("dbEngine").asText()).isEqualTo("sqlite");
        assertThat(root.get("requestCount").asInt()).isEqualTo(25);
        assertThat(root.get("runs")).hasSize(2);
        assertThat(root.get("runs").get(0).get("runLabel").asText()).isEqualTo("AOTCache OFF");
        assertThat(root.get("runs").get(1).get("runLabel").asText()).isEqualTo("AOTCache ON");
        assertThat(root.get("runs").get(1).get("jvmAotFlags").get(0).asText()).contains("-XX:AOTCache=");
        assertThat(root.get("comparison").get("ttfrSpeedupFactor").asDouble()).isGreaterThan(1.5);
        assertThat(root.get("comparison").get("ttfrReductionPercent").asDouble()).isPositive();
    }

    @Test
    void parsesCliFlagsAndSystemPropertiesCleanly() {
        String[] cli = {
                "--jar=/tmp/store-app.jar",
                "--aotMode=compare",
                "--aotCache=/tmp/store-app-sqlite.aot",
                "--dbEngine=sqlite",
                "--requests=150",
                "--seed=987654",
                "--outputDir=" + tempDir
        };

        BenchmarkConfig config = BenchmarkConfig.fromArgsAndProperties(cli, Map.of(
                "db.engine", "h2",
                "perf.requests", "50"
        ));

        assertThat(config.jarPath()).isEqualTo(Path.of("/tmp/store-app.jar"));
        assertThat(config.aotMode()).isEqualTo(BenchmarkAotMode.COMPARE);
        assertThat(config.aotCacheFile()).isEqualTo(Path.of("/tmp/store-app-sqlite.aot"));
        assertThat(config.dbEngine()).isEqualTo(DatabaseEngine.SQLITE);
        assertThat(config.requestCount()).isEqualTo(150);
        assertThat(config.seed()).isEqualTo(987654L);
        assertThat(config.outputDir()).isEqualTo(tempDir.toAbsolutePath().normalize());

        // Missing aotCache when aotMode=true must fail fast
        assertThatThrownBy(() -> BenchmarkConfig.fromArgsAndProperties(
                new String[]{"--jar=/tmp/store-app.jar", "--aotMode=true"},
                Map.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("aotCacheFile");
    }

    static final class SampleFixtures {
        static BenchmarkSuiteResult buildCompareSuite(DatabaseEngine engine, int sampleCount) {
            SingleRunResult off = buildRun("aot-off", "AOTCache OFF", false, engine, sampleCount,
                    920_000_000L, 18.0, 2.8, List.of());
            SingleRunResult on = buildRun("aot-on", "AOTCache ON", true, engine, sampleCount,
                    370_000_000L, 6.5, 1.4, List.of("-XX:AOTCache=/tmp/store-app.aot"));
            ComparisonSummary cmp = ComparisonSummary.compute(off.stats(), on.stats());
            return new BenchmarkSuiteResult(
                    Instant.parse("2026-04-15T12:00:00Z"),
                    BenchmarkAotMode.COMPARE,
                    engine,
                    sampleCount,
                    42L,
                    "27",
                    List.of(off, on),
                    cmp
            );
        }

        static BenchmarkSuiteResult buildSingleSuite(boolean aotEnabled, DatabaseEngine engine, int sampleCount) {
            SingleRunResult single = buildRun(
                    aotEnabled ? "aot-on" : "aot-off",
                    aotEnabled ? "AOTCache ON" : "AOTCache OFF",
                    aotEnabled,
                    engine,
                    sampleCount,
                    aotEnabled ? 390_000_000L : 880_000_000L,
                    aotEnabled ? 6.0 : 16.0,
                    aotEnabled ? 1.5 : 2.9,
                    aotEnabled ? List.of("-XX:AOTCache=/tmp/store-app.aot") : List.of()
            );
            return new BenchmarkSuiteResult(
                    Instant.parse("2026-04-15T12:00:00Z"),
                    aotEnabled ? BenchmarkAotMode.TRUE : BenchmarkAotMode.FALSE,
                    engine,
                    sampleCount,
                    42L,
                    "27",
                    List.of(single),
                    null
            );
        }

        private static SingleRunResult buildRun(
                String runId,
                String label,
                boolean aotEnabled,
                DatabaseEngine engine,
                int n,
                long ttfrNanos,
                double initialWarmupMs,
                double steadyMs,
                List<String> aotFlags
        ) {
            List<ExecutionBranch> plan = WorkloadClient.sampleBranchPlan(n, 42L);
            List<RequestSample> samples = new ArrayList<>(n);
            long totalWorkloadNanos = 0L;
            for (int i = 0; i < n; i++) {
                ExecutionBranch br = plan.get(i);
                double decay = Math.exp(-i / 6.0);
                double ms = steadyMs + (initialWarmupMs - steadyMs) * decay + ((i % 5) * 0.18);
                long nanos = Math.round(ms * 1_000_000.0);
                totalWorkloadNanos += nanos;
                samples.add(RequestSample.ofNanos(
                        label,
                        i + 1,
                        br.httpMethod(),
                        br.endpointTemplate(),
                        br,
                        br,
                        br.expectedHttpStatus(),
                        nanos
                ));
            }
            LatencyStats stats = LatencyStatsCalculator.calculate(ttfrNanos, totalWorkloadNanos, samples);
            return new SingleRunResult(
                    runId,
                    label,
                    aotEnabled,
                    engine,
                    42L,
                    "27",
                    aotFlags,
                    18,
                    ttfrNanos,
                    ttfrNanos / 1_000.0,
                    ttfrNanos / 1_000_000.0,
                    totalWorkloadNanos,
                    stats,
                    samples
            );
        }
    }
}
