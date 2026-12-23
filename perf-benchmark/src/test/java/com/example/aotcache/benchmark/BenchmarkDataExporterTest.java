package com.example.aotcache.benchmark;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.example.aotcache.benchmark.BenchmarkSuiteResult.ComparisonSummary;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BenchmarkDataExporterTest {

    @Test
    void exportsValidMetricsCsvAndRoundTrippableSummaryJson(@TempDir Path tempDir) throws Exception {
        var suite = buildSampleCompareSuite();
        var exporter = new BenchmarkDataExporter();

        var reportDir = tempDir.resolve("build/reports/perf");
        var artifacts = exporter.export(suite, reportDir);

        assertThat(artifacts.metricsCsv()).isEqualTo(reportDir.resolve("metrics.csv")).exists();
        assertThat(artifacts.summaryJson()).isEqualTo(reportDir.resolve("summary.json")).exists();

        var csvLines = Files.readAllLines(artifacts.metricsCsv(), StandardCharsets.UTF_8);
        // Header + 2 baseline samples + 2 aot-cache samples = 5 lines
        assertThat(csvLines).hasSize(5);
        assertThat(csvLines.getFirst()).isEqualTo(BenchmarkDataExporter.CSV_HEADER);
        assertThat(csvLines.get(1)).startsWith("baseline,false,850000000,850.000000,0,CATALOG_FAST_HOT_LIST,CATALOG_FAST_HOT_LIST,CATALOG,GET,");
        assertThat(csvLines.get(3)).startsWith("aot-cache,true,250000000,250.000000,0,CATALOG_FAST_HOT_LIST,CATALOG_FAST_HOT_LIST,CATALOG,GET,");

        // Verify Jackson round-trip deserialization of summary.json
        var jsonText = Files.readString(artifacts.summaryJson(), StandardCharsets.UTF_8);
        assertThat(jsonText).contains("\"mode\" : \"compare\"");

        var roundTripped = ContractJson.mapper()
                .readValue(jsonText, BenchmarkSuiteResult.class);
        assertThat(roundTripped.mode()).isEqualTo(AotMode.COMPARE);
        assertThat(roundTripped.requestCount()).isEqualTo(2);
        assertThat(roundTripped.seed()).isEqualTo(777L);
        assertThat(roundTripped.runs()).hasSize(2);
        var comparison = requireNonNull(roundTripped.comparison());
        assertThat(comparison.ttfrSpeedupFactor()).isCloseTo(850.0 / 250.0, within(1e-6));
        assertThat(roundTripped.baselineRun()).isPresent();
        assertThat(roundTripped.baselineRun().orElseThrow().samples()).hasSize(2);
        assertThat(roundTripped.aotCacheRun()).isPresent();
        assertThat(roundTripped.aotCacheRun().orElseThrow().samples()).hasSize(2);

        // Also verify console summary formatting in PerfBenchmarkMain
        var consoleBuffer = new ByteArrayOutputStream();
        PerfBenchmarkMain.printSummary(suite, new PrintStream(consoleBuffer, true, StandardCharsets.UTF_8));
        var consoleOutput = consoleBuffer.toString(StandardCharsets.UTF_8);
        assertThat(consoleOutput)
                .contains("mode=compare")
                .contains("[baseline | aotCache=false]")
                .contains("[aot-cache | aotCache=true]")
                .contains("[compare] TTFR:");
    }

    @Test
    void escapesCommasQuotesAndNewlinesInCsvFields() {
        assertThat(BenchmarkDataExporter.escapeCsv("plain")).isEqualTo("plain");
        assertThat(BenchmarkDataExporter.escapeCsv("a,b")).isEqualTo("\"a,b\"");
        assertThat(BenchmarkDataExporter.escapeCsv("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(BenchmarkDataExporter.escapeCsv(null)).isEmpty();
    }

    private static BenchmarkSuiteResult buildSampleCompareSuite() {
        var t = Instant.parse("2026-06-01T12:00:00Z");

        var baselineSamples = LatencyStatsCalculator.attachMovingAverages(List.of(
                new RequestSample(
                        0,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST.category(),
                        "GET",
                        "/api/products?featuredOnly=true&page=0&size=20",
                        200,
                        200,
                        12_000_000L,
                        12.0,
                        0.0,
                        862.0
                ),
                new RequestSample(
                        1,
                        ExecutionBranch.QUOTE_STANDARD,
                        ExecutionBranch.QUOTE_STANDARD,
                        ExecutionBranch.QUOTE_STANDARD.category(),
                        "POST",
                        "/api/pricing/quote",
                        200,
                        200,
                        8_000_000L,
                        8.0,
                        0.0,
                        870.0
                )
        ), 2);
        var baseStats = LatencyStatsCalculator.calculateFromSamples(baselineSamples);
        var baselineRun = new BenchmarkRunResult(
                "baseline",
                false,
                t,
                850_000_000L,
                850.0,
                14,
                2,
                new HealthMetadataResponse(
                        "UP",
                        10L,
                        20L,
                        30L,
                        "27",
                        "jdbc:h2:file:./build/data/store-db/retail",
                        "org.h2.Driver",
                        false,
                        List.of()),
                baseStats,
                baselineSamples.stream().map(RequestSample::movingAverageMillis).toList(),
                Map.of(),
                baselineSamples
        );

        var aotSamples = LatencyStatsCalculator.attachMovingAverages(List.of(
                new RequestSample(
                        0,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST.category(),
                        "GET",
                        "/api/products?featuredOnly=true&page=0&size=20",
                        200,
                        200,
                        4_000_000L,
                        4.0,
                        0.0,
                        254.0
                ),
                new RequestSample(
                        1,
                        ExecutionBranch.QUOTE_STANDARD,
                        ExecutionBranch.QUOTE_STANDARD,
                        ExecutionBranch.QUOTE_STANDARD.category(),
                        "POST",
                        "/api/pricing/quote",
                        200,
                        200,
                        3_000_000L,
                        3.0,
                        0.0,
                        257.0
                )
        ), 2);
        var aotStats = LatencyStatsCalculator.calculateFromSamples(aotSamples);
        var aotRun = new BenchmarkRunResult(
                "aot-cache",
                true,
                t.plusSeconds(2),
                250_000_000L,
                250.0,
                5,
                2,
                new HealthMetadataResponse(
                        "UP",
                        10L,
                        20L,
                        22L,
                        "27",
                        "jdbc:h2:file:./build/data/store-db/retail",
                        "org.h2.Driver",
                        true,
                        List.of("-XX:AOTCache=store-app.aot")),
                aotStats,
                aotSamples.stream().map(RequestSample::movingAverageMillis).toList(),
                Map.of(),
                aotSamples
        );

        return new BenchmarkSuiteResult(
                AotMode.COMPARE,
                t.plusSeconds(3),
                2,
                777L,
                2,
                List.of(baselineRun, aotRun),
                ComparisonSummary.between(baselineRun, aotRun)
        );
    }
}
