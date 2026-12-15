package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ExecutionBranch;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregated cold-start TTFR and post-startup latency statistics for a single benchmark run.
 */
public record LatencyStats(
        @JsonProperty("ttfrMillis") double ttfrMillis,
        @JsonProperty("ttfrMicros") double ttfrMicros,
        @JsonProperty("sampleCount") int sampleCount,
        @JsonProperty("totalWorkloadDurationMillis") double totalWorkloadDurationMillis,
        @JsonProperty("throughputRequestsPerSec") double throughputRequestsPerSec,
        @JsonProperty("minMillis") double minMillis,
        @JsonProperty("meanMillis") double meanMillis,
        @JsonProperty("p50Millis") double p50Millis,
        @JsonProperty("p90Millis") double p90Millis,
        @JsonProperty("p95Millis") double p95Millis,
        @JsonProperty("p99Millis") double p99Millis,
        @JsonProperty("maxMillis") double maxMillis,
        @JsonProperty("branchCounts") Map<ExecutionBranch, Long> branchCounts,
        @JsonProperty("httpStatusCounts") Map<Integer, Long> httpStatusCounts
) {

    public LatencyStats {
        if (ttfrMillis < 0.0 || !Double.isFinite(ttfrMillis)) {
            throw new IllegalArgumentException("ttfrMillis must be finite and >= 0, got: " + ttfrMillis);
        }
        if (sampleCount < 0) {
            throw new IllegalArgumentException("sampleCount must be >= 0, got: " + sampleCount);
        }
        Objects.requireNonNull(branchCounts, "branchCounts must not be null");
        Objects.requireNonNull(httpStatusCounts, "httpStatusCounts must not be null");

        EnumMap<ExecutionBranch, Long> normalizedBranches = new EnumMap<>(ExecutionBranch.class);
        normalizedBranches.putAll(branchCounts);
        branchCounts = Collections.unmodifiableMap(normalizedBranches);
        httpStatusCounts = Map.copyOf(httpStatusCounts);
    }
}
