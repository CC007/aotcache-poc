package com.example.aotcache.benchmark;

import com.example.aotcache.contract.DatabaseEngine;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Complete result of a benchmark suite execution across one run ({@code true} or {@code false})
 * or two back-to-back runs ({@code compare}: {@code AOTCache OFF} vs {@code AOTCache ON}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BenchmarkSuiteResult(
        @JsonProperty("generatedAt") Instant generatedAt,
        @JsonProperty("aotMode") BenchmarkAotMode aotMode,
        @JsonProperty("dbEngine") DatabaseEngine dbEngine,
        @JsonProperty("requestCount") int requestCount,
        @JsonProperty("seed") long seed,
        @JsonProperty("benchmarkJvmVersion") String benchmarkJvmVersion,
        @JsonProperty("runs") List<SingleRunResult> runs,
        @JsonProperty("comparison") ComparisonSummary comparison
) {

    public BenchmarkSuiteResult {
        Objects.requireNonNull(generatedAt, "generatedAt must not be null");
        Objects.requireNonNull(aotMode, "aotMode must not be null");
        Objects.requireNonNull(dbEngine, "dbEngine must not be null");
        Objects.requireNonNull(benchmarkJvmVersion, "benchmarkJvmVersion must not be null");
        runs = List.copyOf(Objects.requireNonNull(runs, "runs must not be null"));
        if (runs.isEmpty()) {
            throw new IllegalArgumentException("runs must contain at least 1 SingleRunResult");
        }
    }

    public boolean isComparison() {
        return comparison != null && runs.size() >= 2;
    }

    public Optional<SingleRunResult> baselineRun() {
        return runs.stream().filter(r -> !r.aotCacheEnabled()).findFirst();
    }

    public Optional<SingleRunResult> cachedRun() {
        return runs.stream().filter(SingleRunResult::aotCacheEnabled).findFirst();
    }

    /**
     * Paths to all report and chart files written by {@link BenchmarkOrchestrator}.
     */
    public record GeneratedArtifacts(
            Path outputDir,
            Path metricsCsv,
            Path summaryJson,
            Path htmlReport,
            Path pngChart
    ) {
    }
}
