package com.example.aotcache.client.scenario;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.util.Objects;

/**
 * Descriptor for an ordered traffic scenario and its target execution probability.
 */
public record ScenarioSpec(
        ExecutionBranch branch,
        BranchCategory category,
        int basisPoints,
        int frequencyWeight,
        double targetProbability,
        double withinCategoryShare,
        String httpMethod,
        String endpointTemplate,
        int expectedHttpStatus,
        String scenarioSummary
) {
    public ScenarioSpec {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(httpMethod, "httpMethod");
        Objects.requireNonNull(endpointTemplate, "endpointTemplate");
        Objects.requireNonNull(scenarioSummary, "scenarioSummary");
        if (basisPoints <= 0) {
            throw new IllegalArgumentException("basisPoints must be positive");
        }
        if (frequencyWeight <= 0) {
            throw new IllegalArgumentException("frequencyWeight must be positive");
        }
        if (!Double.isFinite(targetProbability) || targetProbability <= 0.0 || targetProbability >= 1.0) {
            throw new IllegalArgumentException("targetProbability must be finite and in (0, 1)");
        }
        if (!Double.isFinite(withinCategoryShare) || withinCategoryShare <= 0.0 || withinCategoryShare > 1.0) {
            throw new IllegalArgumentException("withinCategoryShare must be finite and in (0, 1]");
        }
    }

    public double withinDomainShare() {
        return withinCategoryShare;
    }
}
