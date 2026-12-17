package com.example.aotcache.client.scenario;

import com.example.aotcache.contract.BranchCategory;

import java.util.List;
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
    public ValidationResult {
        Objects.requireNonNull(observedCategoryShares, "observedCategoryShares");
        Objects.requireNonNull(evaluations, "evaluations");
        Objects.requireNonNull(violations, "violations");
        observedCategoryShares = Map.copyOf(observedCategoryShares);
        evaluations = List.copyOf(evaluations);
        violations = List.copyOf(violations);
    }

    public boolean isValid() {
        return passed;
    }

    public Map<BranchCategory, Double> observedDomainShares() {
        return observedCategoryShares;
    }
}
