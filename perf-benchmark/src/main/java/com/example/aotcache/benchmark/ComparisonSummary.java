package com.example.aotcache.benchmark;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Relative speedup and latency reduction deltas when comparing {@code AOTCache OFF} (baseline)
 * against {@code AOTCache ON} (cached).
 *
 * <p>Positive reduction percentages indicate lower latency with AOTCache enabled:
 * {@code reductionPercent = ((baseline - cached) / baseline) * 100.0}.
 * Speedup factor is {@code baseline / cached} (e.g. {@code 2.4x} faster startup).
 */
public record ComparisonSummary(
        @JsonProperty("baselineTtfrMillis") double baselineTtfrMillis,
        @JsonProperty("cachedTtfrMillis") double cachedTtfrMillis,
        @JsonProperty("ttfrDeltaMillis") double ttfrDeltaMillis,
        @JsonProperty("ttfrReductionPercent") double ttfrReductionPercent,
        @JsonProperty("ttfrSpeedupFactor") double ttfrSpeedupFactor,
        @JsonProperty("meanReductionPercent") double meanReductionPercent,
        @JsonProperty("p50ReductionPercent") double p50ReductionPercent,
        @JsonProperty("p90ReductionPercent") double p90ReductionPercent,
        @JsonProperty("p95ReductionPercent") double p95ReductionPercent,
        @JsonProperty("p99ReductionPercent") double p99ReductionPercent,
        @JsonProperty("throughputGainPercent") double throughputGainPercent
) {

    public static ComparisonSummary compute(LatencyStats baselineOff, LatencyStats cachedOn) {
        double baseTtfr = baselineOff.ttfrMillis();
        double cachedTtfr = cachedOn.ttfrMillis();
        double ttfrDelta = baseTtfr - cachedTtfr;
        double ttfrReductionPct = reductionPercent(baseTtfr, cachedTtfr);
        double ttfrSpeedup = cachedTtfr > 0.0 ? baseTtfr / cachedTtfr : 1.0;

        return new ComparisonSummary(
                baseTtfr,
                cachedTtfr,
                ttfrDelta,
                ttfrReductionPct,
                ttfrSpeedup,
                reductionPercent(baselineOff.meanMillis(), cachedOn.meanMillis()),
                reductionPercent(baselineOff.p50Millis(), cachedOn.p50Millis()),
                reductionPercent(baselineOff.p90Millis(), cachedOn.p90Millis()),
                reductionPercent(baselineOff.p95Millis(), cachedOn.p95Millis()),
                reductionPercent(baselineOff.p99Millis(), cachedOn.p99Millis()),
                gainPercent(baselineOff.throughputRequestsPerSec(), cachedOn.throughputRequestsPerSec())
        );
    }

    private static double reductionPercent(double baseline, double candidate) {
        if (baseline <= 0.0 || !Double.isFinite(baseline) || !Double.isFinite(candidate)) {
            return 0.0;
        }
        return ((baseline - candidate) / baseline) * 100.0;
    }

    private static double gainPercent(double baseline, double candidate) {
        if (baseline <= 0.0 || !Double.isFinite(baseline) || !Double.isFinite(candidate)) {
            return 0.0;
        }
        return ((candidate - baseline) / baseline) * 100.0;
    }
}
