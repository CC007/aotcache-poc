package com.example.aotcache.client.scenario;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.util.Objects;

/**
 * Compact weight record pairing an {@link ExecutionBranch} with its normalized probability
 * and integer basis-point weight.
 */
public record BranchWeight(
        ExecutionBranch branch,
        BranchCategory category,
        int basisPoints,
        double probability,
        double domainShare
) {
    public BranchWeight {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(category, "category");
        if (basisPoints <= 0) {
            throw new IllegalArgumentException("basisPoints must be positive");
        }
        if (!Double.isFinite(probability) || probability <= 0.0 || probability >= 1.0) {
            throw new IllegalArgumentException("probability must be finite and in (0, 1)");
        }
        if (!Double.isFinite(domainShare) || domainShare <= 0.0 || domainShare > 1.0) {
            throw new IllegalArgumentException("domainShare must be finite and in (0, 1]");
        }
    }
}
