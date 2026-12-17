package com.example.aotcache.client.workload;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Structured outcome of validating observed {@link ExecutionBranch} counts against a
 * {@link BranchDistributionSpec} using both per-branch/per-category tolerance bounds and
 * Pearson's chi-squared goodness-of-fit test.
 */
public record DistributionValidationResult(
        boolean valid,
        long totalObservations,
        double chiSquaredStatistic,
        int degreesOfFreedom,
        double pValue,
        double significanceLevel,
        Map<ExecutionBranch, BranchRatioDeviation> branchDeviations,
        Map<BranchCategory, Double> observedCategoryRatios,
        List<String> violations
) {

    public DistributionValidationResult {
        if (totalObservations < 0) {
            throw new IllegalArgumentException("totalObservations must be >= 0: " + totalObservations);
        }
        if (degreesOfFreedom < 0) {
            throw new IllegalArgumentException("degreesOfFreedom must be >= 0: " + degreesOfFreedom);
        }
        Objects.requireNonNull(branchDeviations, "branchDeviations");
        Objects.requireNonNull(observedCategoryRatios, "observedCategoryRatios");
        Objects.requireNonNull(violations, "violations");

        EnumMap<ExecutionBranch, BranchRatioDeviation> copiedBranches = new EnumMap<>(ExecutionBranch.class);
        copiedBranches.putAll(branchDeviations);
        branchDeviations = Collections.unmodifiableMap(copiedBranches);

        EnumMap<BranchCategory, Double> copiedCategories = new EnumMap<>(BranchCategory.class);
        copiedCategories.putAll(observedCategoryRatios);
        observedCategoryRatios = Collections.unmodifiableMap(copiedCategories);

        violations = List.copyOf(violations);
    }

    /**
     * Throws an {@link AssertionError} with a detailed diagnostic summary if {@link #valid()} is {@code false}.
     */
    public void assertValid() {
        if (!valid) {
            throw new AssertionError("Branch distribution validation failed (n=" + totalObservations
                    + ", chi2=" + String.format("%.4f", chiSquaredStatistic)
                    + ", df=" + degreesOfFreedom
                    + ", p=" + String.format("%.6f", pValue)
                    + ", alpha=" + significanceLevel
                    + "): " + String.join("; ", violations));
        }
    }

    /**
     * Per-branch comparison between observed and expected workload frequencies.
     */
    public record BranchRatioDeviation(
            ExecutionBranch branch,
            long observedCount,
            double expectedCount,
            double observedRatio,
            double expectedProbability,
            double absoluteRatioError,
            double maxAllowedRatioError,
            boolean withinTolerance
    ) {
        public BranchRatioDeviation {
            Objects.requireNonNull(branch, "branch");
        }
    }
}
