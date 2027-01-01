package com.example.aotcache.client.scenario;

import com.example.aotcache.contract.BranchCategory;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregate statistical validation result across all 20 branches and all 4 domain categories.
 */
public record ValidationResult(
        boolean passed,
        long totalSamples,
        double chiSquareStatistic,
        int degreesOfFreedom,
        double reducedChiSquare,
        Map<BranchCategory, Double> observedCategoryShares,
        List<BranchEvaluation> evaluations,
        List<String> violations
) {
    @SuppressWarnings("Var")
    public ValidationResult {
        Objects.requireNonNull(observedCategoryShares, "observedCategoryShares");
        Objects.requireNonNull(evaluations, "evaluations");
        Objects.requireNonNull(violations, "violations");
        observedCategoryShares = Map.copyOf(observedCategoryShares);
        evaluations = List.copyOf(evaluations);
        violations = List.copyOf(violations);
    }

    /**
     * Throws an {@link AssertionError} with a detailed diagnostic summary when {@link #passed()} is {@code false}.
     */
    public void assertPassed() {
        if (!passed) {
            throw new AssertionError("Branch distribution validation failed (N=" + totalSamples
                    + ", chi2=" + String.format(Locale.ROOT, "%.4f", chiSquareStatistic)
                    + ", df=" + degreesOfFreedom
                    + ", reducedChi2=" + String.format(Locale.ROOT, "%.4f", reducedChiSquare)
                    + "): " + String.join("; ", violations));
        }
    }
}
