package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ExecutionBranch;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Single post-startup HTTP request sample captured during a benchmark run.
 */
public record RequestSample(
        @JsonProperty("runLabel") String runLabel,
        @JsonProperty("sequenceIndex") int sequenceIndex,
        @JsonProperty("httpMethod") String httpMethod,
        @JsonProperty("endpoint") String endpoint,
        @JsonProperty("targetBranch") ExecutionBranch targetBranch,
        @JsonProperty("observedBranch") ExecutionBranch observedBranch,
        @JsonProperty("httpStatus") int httpStatus,
        @JsonProperty("latencyNanos") long latencyNanos,
        @JsonProperty("latencyMicros") double latencyMicros,
        @JsonProperty("latencyMillis") double latencyMillis
) {

    public RequestSample {
        Objects.requireNonNull(runLabel, "runLabel must not be null");
        if (sequenceIndex <= 0) {
            throw new IllegalArgumentException("sequenceIndex must be >= 1, got: " + sequenceIndex);
        }
        Objects.requireNonNull(httpMethod, "httpMethod must not be null");
        Objects.requireNonNull(endpoint, "endpoint must not be null");
        Objects.requireNonNull(targetBranch, "targetBranch must not be null");
        Objects.requireNonNull(observedBranch, "observedBranch must not be null");
        if (latencyNanos < 0L) {
            throw new IllegalArgumentException("latencyNanos must be non-negative, got: " + latencyNanos);
        }
    }

    public static RequestSample ofNanos(
            String runLabel,
            int sequenceIndex,
            String httpMethod,
            String endpoint,
            ExecutionBranch targetBranch,
            ExecutionBranch observedBranch,
            int httpStatus,
            long latencyNanos
    ) {
        return new RequestSample(
                runLabel,
                sequenceIndex,
                httpMethod,
                endpoint,
                targetBranch,
                observedBranch,
                httpStatus,
                latencyNanos,
                latencyNanos / 1_000.0,
                latencyNanos / 1_000_000.0
        );
    }
}
