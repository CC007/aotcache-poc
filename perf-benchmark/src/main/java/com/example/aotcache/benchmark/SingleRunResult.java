package com.example.aotcache.benchmark;

import com.example.aotcache.contract.DatabaseEngine;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/**
 * Complete telemetry and statistics for a single cold-start benchmark run
 * (either {@code AOTCache OFF} or {@code AOTCache ON}).
 */
public record SingleRunResult(
        @JsonProperty("runId") String runId,
        @JsonProperty("runLabel") String runLabel,
        @JsonProperty("aotCacheEnabled") boolean aotCacheEnabled,
        @JsonProperty("dbEngine") DatabaseEngine dbEngine,
        @JsonProperty("seed") long seed,
        @JsonProperty("javaVersion") String javaVersion,
        @JsonProperty("jvmAotFlags") List<String> jvmAotFlags,
        @JsonProperty("probeAttempts") int probeAttempts,
        @JsonProperty("ttfrNanos") long ttfrNanos,
        @JsonProperty("ttfrMicros") double ttfrMicros,
        @JsonProperty("ttfrMillis") double ttfrMillis,
        @JsonProperty("workloadElapsedNanos") long workloadElapsedNanos,
        @JsonProperty("stats") LatencyStats stats,
        @JsonProperty("samples") List<RequestSample> samples
) {

    public SingleRunResult {
        Objects.requireNonNull(runId, "runId must not be null");
        Objects.requireNonNull(runLabel, "runLabel must not be null");
        Objects.requireNonNull(dbEngine, "dbEngine must not be null");
        javaVersion = javaVersion == null ? Runtime.version().toString() : javaVersion;
        jvmAotFlags = jvmAotFlags == null ? List.of() : List.copyOf(jvmAotFlags);
        Objects.requireNonNull(stats, "stats must not be null");
        samples = samples == null ? List.of() : List.copyOf(samples);
    }
}
