package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.BenchmarkDataExporter.ExportedArtifacts;
import java.io.PrintStream;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * CLI entrypoint invoked by {@code ./gradlew perfTest [-PaotCache=false|true|compare]}.
 */
public enum PerfBenchmarkMain {
    ; // no instance

    public static void main(String[] args) throws Exception {
        var config = BenchmarkConfig.fromSystemProperties();
        var runner = new ColdStartBenchmarkRunner();
        var exporter = new BenchmarkDataExporter();

        var exported = executeAndExport(config, runner, exporter, System.out);
        System.out.printf(Locale.ROOT, "Exported CSV metrics : %s%n", exported.metricsCsv());
        System.out.printf(Locale.ROOT, "Exported JSON summary: %s%n", exported.summaryJson());
    }

    public static ExportedArtifacts executeAndExport(
            BenchmarkConfig config,
            ColdStartBenchmarkRunner runner,
            BenchmarkDataExporter exporter,
            @Nullable PrintStream out
    ) throws Exception {
        var suiteResult = runner.runSuite(config);
        var artifacts = exporter.export(suiteResult, config.reportDir());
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
        for (var run : suiteResult.runs()) {
            var stats = run.latencyStats();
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
        var comparison = suiteResult.comparison();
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
