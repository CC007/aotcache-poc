package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.BenchmarkDataExporter.ExportedArtifacts;
import com.example.aotcache.benchmark.BenchmarkSuiteResult.ComparisonSummary;
import com.example.aotcache.benchmark.LatencyStatsCalculator.LatencySummaryStats;

import java.io.PrintStream;
import java.util.Locale;

/**
 * CLI entrypoint invoked by {@code ./gradlew perfTest [-PaotCache=false|true|compare]}.
 */
public enum PerfBenchmarkMain {
    ; // no instance

    public static void main(String[] args) throws Exception {
        BenchmarkConfig config = BenchmarkConfig.fromSystemProperties();
        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner();
        BenchmarkDataExporter exporter = new BenchmarkDataExporter();

        ExportedArtifacts exported = executeAndExport(config, runner, exporter, System.out);
        System.out.printf(Locale.ROOT, "Exported CSV metrics : %s%n", exported.metricsCsv());
        System.out.printf(Locale.ROOT, "Exported JSON summary: %s%n", exported.summaryJson());
        System.out.printf(Locale.ROOT, "Exported PNG chart   : %s%n", exported.chartPng());
    }

    public static ExportedArtifacts executeAndExport(
            BenchmarkConfig config,
            ColdStartBenchmarkRunner runner,
            BenchmarkDataExporter exporter,
            PrintStream out
    ) throws Exception {
        BenchmarkSuiteResult suiteResult = runner.runSuite(config);
        ExportedArtifacts artifacts = exporter.export(suiteResult, config.reportDir());
        if (out != null) {
            printSummary(suiteResult, out);
        }
        return artifacts;
    }

    static void printSummary(BenchmarkSuiteResult suiteResult, PrintStream out) {
        out.printf(
                Locale.ROOT,
                "=== AOTCache Cold-Start & Latency Benchmark (mode=%s, requests=%d, seed=%d) ===%n",
                suiteResult.mode().propertyValue(),
                suiteResult.requestCount(),
                suiteResult.seed()
        );
        for (BenchmarkRunResult run : suiteResult.runs()) {
            LatencySummaryStats stats = run.latencyStats();
            out.printf(
                    Locale.ROOT,
                    "  [%s | aotCache=%s] TTFR=%.3f ms (%d polls) | calls=%d | min=%.3f ms | mean=%.3f ms | p50=%.3f ms | p90=%.3f ms | p95=%.3f ms | p99=%.3f ms | max=%.3f ms%n",
                    run.runLabel(),
                    run.aotCacheEnabled(),
                    run.ttfrMillis(),
                    run.healthPollAttempts(),
                    stats.sampleCount(),
                    stats.minMillis(),
                    stats.meanMillis(),
                    stats.p50Millis(),
                    stats.p90Millis(),
                    stats.p95Millis(),
                    stats.p99Millis(),
                    stats.maxMillis()
            );
        }
        ComparisonSummary comparison = suiteResult.comparison();
        if (comparison != null) {
            out.printf(
                    Locale.ROOT,
                    "  [compare] TTFR: %.3f ms -> %.3f ms (%.2f%% faster, %.2fx speedup) | mean latency: %.3f ms -> %.3f ms (%.2f%%) | p95: %.3f ms -> %.3f ms (%.2f%%)%n",
                    comparison.baselineTtfrMillis(),
                    comparison.aotCacheTtfrMillis(),
                    comparison.ttfrImprovementPercent(),
                    comparison.ttfrSpeedupFactor(),
                    comparison.baselineMeanLatencyMillis(),
                    comparison.aotCacheMeanLatencyMillis(),
                    comparison.meanLatencyImprovementPercent(),
                    comparison.baselineP95LatencyMillis(),
                    comparison.aotCacheP95LatencyMillis(),
                    comparison.p95LatencyImprovementPercent()
            );
        }
    }
}
