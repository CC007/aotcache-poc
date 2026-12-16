package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.LatencyStatsCalculator.LatencySummaryStats;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Complete result of a single cold-start benchmark execution (either baseline without AOTCache or with AOTCache).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BenchmarkRunResult(
        @JsonProperty("runLabel") String runLabel,
        @JsonProperty("aotCacheEnabled") boolean aotCacheEnabled,
        @JsonProperty("startedAt") Instant startedAt,
        @JsonProperty("ttfrNanos") long ttfrNanos,
        @JsonProperty("ttfrMillis") double ttfrMillis,
        @JsonProperty("healthPollAttempts") int healthPollAttempts,
        @JsonProperty("movingAverageWindow") int movingAverageWindow,
        @JsonProperty("healthMetadata") HealthMetadataResponse healthMetadata,
        @JsonProperty("latencyStats") LatencySummaryStats latencyStats,
        @JsonProperty("movingAverageMillis") List<Double> movingAverageMillis,
        @JsonProperty("branchCounts") Map<ExecutionBranch, Long> branchCounts,
        @JsonProperty("samples") List<RequestSample> samples
) {

    public BenchmarkRunResult {
        Objects.requireNonNull(runLabel, "runLabel");
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(latencyStats, "latencyStats");
        if (ttfrNanos < 0L) {
            throw new IllegalArgumentException("ttfrNanos must be >= 0, got: " + ttfrNanos);
        }
        if (healthPollAttempts <= 0) {
            throw new IllegalArgumentException("healthPollAttempts must be > 0, got: " + healthPollAttempts);
        }
        if (movingAverageWindow <= 0) {
            throw new IllegalArgumentException("movingAverageWindow must be > 0, got: " + movingAverageWindow);
        }
        samples = samples == null ? List.of() : List.copyOf(samples);
        movingAverageMillis = movingAverageMillis == null ? List.of() : List.copyOf(movingAverageMillis);
        branchCounts = normalizeBranchCounts(branchCounts, samples);
    }

    public static String defaultLabel(boolean aotCacheEnabled) {
        return aotCacheEnabled ? "aot-cache" : "baseline";
    }

    private static Map<ExecutionBranch, Long> normalizeBranchCounts(
            Map<ExecutionBranch, Long> providedCounts,
            List<RequestSample> samples
    ) {
        EnumMap<ExecutionBranch, Long> map = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            map.put(branch, 0L);
        }
        if (providedCounts != null && !providedCounts.isEmpty()) {
            for (Map.Entry<ExecutionBranch, Long> entry : providedCounts.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    map.put(entry.getKey(), entry.getValue());
                }
            }
        } else {
            for (RequestSample sample : samples) {
                map.merge(sample.effectiveBranch(), 1L, Long::sum);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
