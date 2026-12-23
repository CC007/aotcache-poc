package com.example.aotcache.benchmark;

import static java.util.Objects.requireNonNull;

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
import org.jspecify.annotations.Nullable;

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
        @JsonProperty("healthMetadata") @Nullable HealthMetadataResponse healthMetadata,
        @JsonProperty("latencyStats") LatencySummaryStats latencyStats,
        @JsonProperty("movingAverageMillis") @Nullable List<Double> movingAverageMillis,
        @JsonProperty("branchCounts") @Nullable Map<ExecutionBranch, Long> branchCounts,
        @JsonProperty("samples") @Nullable List<RequestSample> samples
) {

    @SuppressWarnings("Var")
    public BenchmarkRunResult {
        requireNonNull(runLabel, "runLabel");
        requireNonNull(startedAt, "startedAt");
        requireNonNull(latencyStats, "latencyStats");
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

    @Override
    public List<Double> movingAverageMillis() {
        return movingAverageMillis == null ? List.of() : movingAverageMillis;
    }

    @Override
    public Map<ExecutionBranch, Long> branchCounts() {
        return branchCounts == null ? Map.of() : branchCounts;
    }

    @Override
    public List<RequestSample> samples() {
        return samples == null ? List.of() : samples;
    }

    public static String defaultLabel(boolean aotCacheEnabled) {
        return aotCacheEnabled ? "aot-cache" : "baseline";
    }

    private static Map<ExecutionBranch, Long> normalizeBranchCounts(
            @Nullable Map<ExecutionBranch, Long> providedCounts,
            List<RequestSample> samples
    ) {
        var map = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var branch : ExecutionBranch.values()) {
            map.put(branch, 0L);
        }
        if (providedCounts != null && !providedCounts.isEmpty()) {
            for (var entry : providedCounts.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    map.put(entry.getKey(), entry.getValue());
                }
            }
        } else {
            for (var sample : samples) {
                map.merge(sample.effectiveBranch(), 1L, Long::sum);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
