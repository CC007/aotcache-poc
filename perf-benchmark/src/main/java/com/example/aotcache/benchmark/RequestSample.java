package com.example.aotcache.benchmark;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Per-call post-startup request latency measurement recorded immediately after cold-start readiness.
 */
public record RequestSample(
        @JsonProperty("sequenceIndex") int sequenceIndex,
        @JsonProperty("expectedBranch") ExecutionBranch expectedBranch,
        @JsonProperty("observedBranch") ExecutionBranch observedBranch,
        @JsonProperty("category") @JsonAlias("domain") BranchCategory category,
        @JsonProperty("httpMethod") String httpMethod,
        @JsonProperty("requestPath") String requestPath,
        @JsonProperty("httpStatus") int httpStatus,
        @JsonProperty("expectedHttpStatus") int expectedHttpStatus,
        @JsonProperty("latencyNanos") long latencyNanos,
        @JsonProperty("latencyMillis") double latencyMillis,
        @JsonProperty("movingAverageMillis") double movingAverageMillis,
        @JsonProperty("elapsedSinceStartMillis") double elapsedSinceStartMillis
) {

    public RequestSample {
        if (sequenceIndex < 0) {
            throw new IllegalArgumentException("sequenceIndex must be >= 0, got: " + sequenceIndex);
        }
        Objects.requireNonNull(expectedBranch, "expectedBranch");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(httpMethod, "httpMethod");
        Objects.requireNonNull(requestPath, "requestPath");
        if (latencyNanos < 0L) {
            throw new IllegalArgumentException("latencyNanos must be >= 0, got: " + latencyNanos);
        }
    }

    public ExecutionBranch effectiveBranch() {
        return observedBranch != null ? observedBranch : expectedBranch;
    }

    public RequestSample withMovingAverageMillis(double computedMovingAverageMillis) {
        return new RequestSample(
                sequenceIndex,
                expectedBranch,
                observedBranch,
                category,
                httpMethod,
                requestPath,
                httpStatus,
                expectedHttpStatus,
                latencyNanos,
                latencyMillis,
                computedMovingAverageMillis,
                elapsedSinceStartMillis
        );
    }
}
