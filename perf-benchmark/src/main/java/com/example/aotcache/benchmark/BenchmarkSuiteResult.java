package com.example.aotcache.benchmark;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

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
        @JsonProperty("runs") @Nullable List<BenchmarkRunResult> runs,
        @JsonProperty("comparison") @Nullable ComparisonSummary comparison
) {

    @SuppressWarnings("Var")
    public BenchmarkSuiteResult {
        requireNonNull(mode, "mode");
        requireNonNull(generatedAt, "generatedAt");
        if (requestCount < 0) {
            throw new IllegalArgumentException("requestCount must be >= 0, got: " + requestCount);
        }
        if (movingAverageWindow <= 0) {
            throw new IllegalArgumentException("movingAverageWindow must be > 0, got: " + movingAverageWindow);
        }
        runs = runs == null ? List.of() : List.copyOf(runs);
    }

    @Override
    public List<BenchmarkRunResult> runs() {
        return runs == null ? List.of() : runs;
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
            requireNonNull(baseline, "baseline");
            requireNonNull(aotCache, "aotCache");

            var baseTtfr = baseline.ttfrMillis();
            var aotTtfr = aotCache.ttfrMillis();
            var ttfrDelta = aotTtfr - baseTtfr;
            var ttfrImprovementPct = percentImprovement(baseTtfr, aotTtfr);
            var speedup = aotTtfr > 0.0 ? baseTtfr / aotTtfr : 0.0;

            var baseMean = baseline.latencyStats().meanMillis();
            var aotMean = aotCache.latencyStats().meanMillis();
            var meanImprovementPct = percentImprovement(baseMean, aotMean);

            var baseP95 = baseline.latencyStats().p95Millis();
            var aotP95 = aotCache.latencyStats().p95Millis();
            var p95ImprovementPct = percentImprovement(baseP95, aotP95);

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
        return runs().stream()
                .filter(not(BenchmarkRunResult::aotCacheEnabled))
                .findFirst();
    }

    public Optional<BenchmarkRunResult> aotCacheRun() {
        return runs().stream()
                .filter(BenchmarkRunResult::aotCacheEnabled)
                .findFirst();
    }
}
