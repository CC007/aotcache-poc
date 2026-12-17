package com.example.aotcache.client.scenario;

import com.example.aotcache.contract.ExecutionBranch;

import java.util.Objects;

/**
 * Per-branch observed vs. expected statistical evaluation entry.
 */
public record BranchEvaluation(
        ExecutionBranch branch,
        long observedCount,
        double expectedCount,
        double observedRatio,
        double targetProbability,
        double lowerBoundRatio,
        double upperBoundRatio,
        double chiSquareContribution,
        boolean withinBounds
) {
    public BranchEvaluation {
        Objects.requireNonNull(branch, "branch");
    }
}
