package com.example.aotcache.benchmark;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Top-level benchmark suite output across {@link AotMode#FALSE}, {@link AotMode#TRUE}, or {@link AotMode#COMPARE}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BenchmarkSuiteResult(
        @JsonProperty("mode") AotMode mode,
        @JsonProperty("generatedAt") Instant generatedAt,
        @JsonProperty("requestCount") int requestCount,
        @JsonProperty("seed") long seed,
        @JsonProperty("movingAverageWindow") int movingAverageWindow,
        @JsonProperty("runs") List<BenchmarkRunResult> runs,
        @JsonProperty("comparison") ComparisonSummary comparison
) {

    public BenchmarkSuiteResult {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(generatedAt, "generatedAt");
        if (requestCount < 0) {
            throw new IllegalArgumentException("requestCount must be >= 0, got: " + requestCount);
        }
        if (movingAverageWindow <= 0) {
            throw new IllegalArgumentException("movingAverageWindow must be > 0, got: " + movingAverageWindow);
        }
        runs = runs == null ? List.of() : List.copyOf(runs);
    }

    /**
     * Relative improvement metrics when both baseline ({@code aotCacheEnabled=false}) and AOTCache
     * ({@code aotCacheEnabled=true}) runs are executed in {@link AotMode#COMPARE}.
     */
    public record ComparisonSummary(
            @JsonProperty("baselineTtfrMillis") double baselineTtfrMillis,
            @JsonProperty("aotCacheTtfrMillis") double aotCacheTtfrMillis,
            @JsonProperty("ttfrDeltaMillis") double ttfrDeltaMillis,
            @JsonProperty("ttfrImprovementPercent") double ttfrImprovementPercent,
            @JsonProperty("ttfrSpeedupFactor") double ttfrSpeedupFactor,
            @JsonProperty("baselineMeanLatencyMillis") double baselineMeanLatencyMillis,
            @JsonProperty("aotCacheMeanLatencyMillis") double aotCacheMeanLatencyMillis,
            @JsonProperty("meanLatencyImprovementPercent") double meanLatencyImprovementPercent,
            @JsonProperty("baselineP95LatencyMillis") double baselineP95LatencyMillis,
            @JsonProperty("aotCacheP95LatencyMillis") double aotCacheP95LatencyMillis,
            @JsonProperty("p95LatencyImprovementPercent") double p95LatencyImprovementPercent
    ) {
        public static ComparisonSummary between(BenchmarkRunResult baseline, BenchmarkRunResult aotCache) {
            Objects.requireNonNull(baseline, "baseline");
            Objects.requireNonNull(aotCache, "aotCache");

            double baseTtfr = baseline.ttfrMillis();
            double aotTtfr = aotCache.ttfrMillis();
            double ttfrDelta = aotTtfr - baseTtfr;
            double ttfrImprovementPct = percentImprovement(baseTtfr, aotTtfr);
            double speedup = aotTtfr > 0.0 ? baseTtfr / aotTtfr : 0.0;

            double baseMean = baseline.latencyStats().meanMillis();
            double aotMean = aotCache.latencyStats().meanMillis();
            double meanImprovementPct = percentImprovement(baseMean, aotMean);

            double baseP95 = baseline.latencyStats().p95Millis();
            double aotP95 = aotCache.latencyStats().p95Millis();
            double p95ImprovementPct = percentImprovement(baseP95, aotP95);

            return new ComparisonSummary(
                    baseTtfr,
                    aotTtfr,
                    ttfrDelta,
                    ttfrImprovementPct,
                    speedup,
                    baseMean,
                    aotMean,
                    meanImprovementPct,
                    baseP95,
                    aotP95,
                    p95ImprovementPct
            );
        }

        private static double percentImprovement(double baselineValue, double candidateValue) {
            if (baselineValue <= 0.0) {
                return 0.0;
            }
            return ((baselineValue - candidateValue) / baselineValue) * 100.0;
        }
    }

    public Optional<BenchmarkRunResult> baselineRun() {
        return runs.stream()
                .filter(Predicate.not(BenchmarkRunResult::aotCacheEnabled))
                .findFirst();
    }

    public Optional<BenchmarkRunResult> aotCacheRun() {
        return runs.stream()
                .filter(BenchmarkRunResult::aotCacheEnabled)
                .findFirst();
    }
}
