package com.example.aotcache.client.utils;

import com.example.aotcache.client.scenario.BranchDistributionSpec;
import com.example.aotcache.client.scenario.BranchEvaluation;
import com.example.aotcache.client.scenario.ValidationResult;
import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Pure statistical validator utility enum verifying observed {@link ExecutionBranch} execution counts
 * against {@link BranchDistributionSpec} using continuity-corrected binomial confidence bands
 * and Pearson's chi-squared goodness-of-fit statistic.
 */
public enum BranchDistributionValidator {
    ; // no instance

    /**
     * Default normal-approximation z-score (~99.994% two-sided confidence per branch).
     */
    public static final double DEFAULT_Z_SCORE = 4.0;

    /**
     * Default minimum absolute ratio floor protecting ~1% branches against finite-sample
     * discretization noise at {@code N = 400..1000}.
     */
    public static final double DEFAULT_SLACK_RATIO = 0.015;

    /**
     * Default maximum reduced Pearson chi-square ({@code chiSquare / df}, {@code df = 19},
     * corresponding to {@code chiSquare <= 52.25}, well above {@code alpha = 1e-4} critical value ~49.6
     * while decisively rejecting uniform or skewed distributions).
     */
    public static final double DEFAULT_MAX_REDUCED_CHI_SQUARE = 2.75;

    /**
     * Minimum expected count threshold before requiring a branch to appear at least once
     * (at {@code E >= 8.0}, {@code P(Binomial == 0) < 0.00033}).
     */
    private static final double MIN_EXPECTED_COUNT_FOR_NON_ZERO_REQUIREMENT = 8.0;

    /**
     * Tallies branch occurrence counts for a sequence of observed {@link ExecutionBranch} executions.
     */
    public static Map<ExecutionBranch, Long> countBranches(Iterable<ExecutionBranch> sequence) {
        Objects.requireNonNull(sequence, "sequence");
        var counts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var branch : ExecutionBranch.values()) {
            counts.put(branch, 0L);
        }
        for (var branch : sequence) {
            Objects.requireNonNull(branch, "sequence must not contain null ExecutionBranch elements");
            counts.merge(branch, 1L, Long::sum);
        }
        return Collections.unmodifiableMap(counts);
    }

    /**
     * Validates observed branch execution counts using default statistical tolerances
     * calibrated for weighted runs from {@code N = 400} through tens of thousands of requests.
     */
    public static ValidationResult validate(Map<ExecutionBranch, ? extends Number> observedCounts) {
        return validate(
                observedCounts,
                DEFAULT_Z_SCORE,
                DEFAULT_SLACK_RATIO,
                DEFAULT_MAX_REDUCED_CHI_SQUARE,
                true
        );
    }

    /**
     * Validates observed branch execution counts against target branch & domain ratios.
     *
     * <p>Per-branch tolerance uses a continuity-corrected normal/binomial band
     * {@code margin = max(zScore * sqrt(p * (1 - p) / N) + 0.5 / N, absoluteRatioSlack) + 0.25 * absoluteRatioSlack},
     * ensuring rare (~1%) branches at moderate sample sizes ({@code N = 400..1000}) do not
     * flake due to integer count discretization while Pearson's chi-squared goodness-of-fit
     * statistic enforces global fidelity across all 20 branches.
     *
     * @param observedCounts        map of branch -> non-negative execution count
     * @param zScore                normal-approximation Z multiplier for binomial standard error (e.g. 4.0)
     * @param absoluteRatioSlack    minimum ratio margin floor (e.g. 0.015 for +/-1.5%)
     * @param maxReducedChiSquare   maximum allowed {@code chiSquare / degreesOfFreedom}
     * @param requireEveryBranchHit when true, requires branches whose expected count is at least
     *                              {@code 8.0} to be observed {@code >= 1}
     */
    public static ValidationResult validate(
            Map<ExecutionBranch, ? extends Number> observedCounts,
            double zScore,
            double absoluteRatioSlack,
            double maxReducedChiSquare,
            boolean requireEveryBranchHit
    ) {
        Objects.requireNonNull(observedCounts, "observedCounts");
        if (!Double.isFinite(zScore) || zScore <= 0.0) {
            throw new IllegalArgumentException("zScore must be finite and positive, got: " + zScore);
        }
        if (!Double.isFinite(absoluteRatioSlack) || absoluteRatioSlack < 0.0) {
            throw new IllegalArgumentException("absoluteRatioSlack must be finite and >= 0, got: " + absoluteRatioSlack);
        }
        if (!Double.isFinite(maxReducedChiSquare) || maxReducedChiSquare <= 0.0) {
            throw new IllegalArgumentException("maxReducedChiSquare must be finite and positive, got: " + maxReducedChiSquare);
        }

        var counts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var entry : observedCounts.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "observedCounts must not contain a null ExecutionBranch key");
        }
        for (var branch : ExecutionBranch.values()) {
            var raw = observedCounts.get(branch);
            var count = extractValidCount(branch, raw);
            counts.put(branch, count);
        }
        var totalSamples = counts.values().stream()
                .mapToLong(Long::longValue)
                .reduce(0L, Math::addExact);

        var orderedScenarios = BranchDistributionSpec.orderedScenarios();
        var degreesOfFreedom = orderedScenarios.size() - 1;
        if (totalSamples <= 0L) {
            return new ValidationResult(
                    false,
                    0L,
                    Double.NaN,
                    degreesOfFreedom,
                    Double.NaN,
                    Map.of(),
                    List.of(),
                    List.of("Total observed sample count must be > 0, got 0")
            );
        }

        var evaluations = new ArrayList<BranchEvaluation>(orderedScenarios.size());
        var violations = new ArrayList<String>();
        var categoryTotals = new EnumMap<BranchCategory, Long>(BranchCategory.class);
        for (var category : BranchCategory.values()) {
            categoryTotals.put(category, 0L);
        }

        var continuityCorrection = 0.5 / totalSamples;

        for (var spec : orderedScenarios) {
            var branch = spec.branch();
            long observed = Objects.requireNonNull(counts.get(branch));
            categoryTotals.merge(spec.category(), observed, Long::sum);

            var p = spec.targetProbability();
            var expected = totalSamples * p;
            var observedRatio = (double) observed / totalSamples;
            var stdErr = Math.sqrt(p * (1.0 - p) / totalSamples);

            var binomialBand = zScore * stdErr + continuityCorrection;
            var margin = Math.max(binomialBand, absoluteRatioSlack) + (0.25 * absoluteRatioSlack);
            var lower = Math.max(0.0, p - margin);
            var upper = Math.min(1.0, p + margin);

            var absDiff = Math.abs(observed - expected);
            var adjustedDiff = expected < 5.0 ? Math.max(0.0, absDiff - 0.5) : absDiff;
            var chiContribution = (adjustedDiff * adjustedDiff) / expected;

            var mustBePositive = requireEveryBranchHit
                    && expected >= MIN_EXPECTED_COUNT_FOR_NON_ZERO_REQUIREMENT;
            var branchHitOk = !mustBePositive || observed > 0L;
            var ratioWithinBounds = observedRatio >= lower && observedRatio <= upper;
            var ok = branchHitOk && ratioWithinBounds;

            if (!branchHitOk) {
                violations.add(String.format(
                        Locale.ROOT,
                        "Branch %s had 0 executions (expected ~%.2f)",
                        branch, expected
                ));
            } else if (!ratioWithinBounds) {
                violations.add(String.format(
                        Locale.ROOT,
                        "Branch %s ratio %.4f (%d/%d) outside bounds [%.4f, %.4f] (target %.4f)",
                        branch, observedRatio, observed, totalSamples, lower, upper, p
                ));
            }

            evaluations.add(new BranchEvaluation(
                    branch,
                    observed,
                    expected,
                    observedRatio,
                    p,
                    lower,
                    upper,
                    chiContribution,
                    ok
            ));
        }

        var chiSquare = evaluations.stream()
                .mapToDouble(BranchEvaluation::chiSquareContribution)
                .sum();

        var categoryShares = new EnumMap<BranchCategory, Double>(BranchCategory.class);
        var categoryWeights = BranchDistributionSpec.domainWeights();

        for (var category : BranchCategory.values()) {
            var observedShare = (double) Objects.requireNonNull(categoryTotals.get(category)) / totalSamples;
            categoryShares.put(category, observedShare);

            double targetShare = Objects.requireNonNull(categoryWeights.get(category));
            var domainStdErr = Math.sqrt(targetShare * (1.0 - targetShare) / totalSamples);
            var domainMargin = Math.max(zScore * domainStdErr + continuityCorrection, absoluteRatioSlack);
            if (observedShare < Math.max(0.0, targetShare - domainMargin)
                    || observedShare > Math.min(1.0, targetShare + domainMargin)) {
                violations.add(String.format(
                        Locale.ROOT,
                        "Domain %s share %.4f outside tolerance around target %.4f (+/- %.4f)",
                        category, observedShare, targetShare, domainMargin
                ));
            }
        }

        var reducedChiSquare = chiSquare / degreesOfFreedom;
        if (reducedChiSquare > maxReducedChiSquare) {
            violations.add(String.format(
                    Locale.ROOT,
                    "Reduced chi-square %.4f (chi2=%.4f, df=%d) exceeded max %.4f",
                    reducedChiSquare, chiSquare, degreesOfFreedom, maxReducedChiSquare
            ));
        }

        return new ValidationResult(
                violations.isEmpty(),
                totalSamples,
                chiSquare,
                degreesOfFreedom,
                reducedChiSquare,
                categoryShares,
                evaluations,
                violations
        );
    }

    private static long extractValidCount(ExecutionBranch branch, @Nullable Number raw) {
        if (raw == null) {
            return 0L;
        }
        var asDouble = raw.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException("Non-finite count for branch " + branch + ": " + raw);
        }
        var count = raw.longValue();
        if (count < 0L || asDouble < 0.0) {
            throw new IllegalArgumentException("Negative count for branch " + branch + ": " + raw);
        }
        if ((raw instanceof Double || raw instanceof Float) && asDouble != (double) count) {
            throw new IllegalArgumentException("Non-integral or out-of-range count for branch " + branch + ": " + raw);
        }
        return count;
    }
}
