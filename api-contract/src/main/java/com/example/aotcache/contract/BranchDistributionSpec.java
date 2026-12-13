package com.example.aotcache.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Canonical workload distribution specification across all {@link ExecutionBranch} paths
 * and statistical validation helpers for weighted traffic suites (e.g., {@code jqwik}).
 *
 * <p>Domain target shares:
 * <ul>
 *     <li>Catalog: 70% (0.700)</li>
 *     <li>Pricing: 15% (0.150)</li>
 *     <li>Inventory: 8% (0.080)</li>
 *     <li>Orders: 7% (0.070)</li>
 * </ul>
 */
public final class BranchDistributionSpec {

    /**
     * Scale factor converting exact decimal probabilities (thousandths) to integer weights
     * suitable for {@code Arbitraries.frequencyOf(...)}.
     */
    public static final int FREQUENCY_SCALE = 1_000;

    public static final double DEFAULT_Z_SCORE = 4.0;
    public static final double DEFAULT_SLACK_RATIO = 0.025;
    public static final double DEFAULT_MAX_REDUCED_CHI_SQUARE = 4.5;

    /**
     * Descriptor for an ordered traffic scenario and its target execution probability.
     */
    public record ScenarioSpec(
            ExecutionBranch branch,
            BranchCategory category,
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
    }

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
    }

    /**
     * Aggregate validation result across all branches and domain categories.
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
    }

    private static final List<ScenarioSpec> ORDERED_SCENARIOS;
    private static final Map<ExecutionBranch, ScenarioSpec> SCENARIOS_BY_BRANCH;
    private static final Map<BranchCategory, Double> DOMAIN_WEIGHTS;

    static {
        EnumMap<BranchCategory, Double> domainMap = new EnumMap<>(BranchCategory.class);
        for (BranchCategory category : BranchCategory.values()) {
            domainMap.put(category, category.targetDomainWeight());
        }
        DOMAIN_WEIGHTS = Collections.unmodifiableMap(domainMap);

        List<ScenarioSpec> specs = List.of(
                // Catalog (700 / 1000 = 0.700)
                createSpec(ExecutionBranch.CATALOG_FAST_HOT_LIST, 260,
                        "Unfiltered featured/hot products fast catalog query"),
                createSpec(ExecutionBranch.CATALOG_FILTERED_SORTED, 200,
                        "Filtered category + price range query with explicit sort"),
                createSpec(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, 160,
                        "Active SKU product detail lookup with stock summary"),
                createSpec(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, 45,
                        "Discontinued SKU lookup returning replacement SKU suggestions"),
                createSpec(ExecutionBranch.PRODUCT_NOT_FOUND, 35,
                        "Unknown SKU lookup returning 404 Not Found"),

                // Pricing (150 / 1000 = 0.150)
                createSpec(ExecutionBranch.QUOTE_STANDARD, 45,
                        "Standard customer tier quote with baseline tax and shipping"),
                createSpec(ExecutionBranch.QUOTE_VIP_TIER, 35,
                        "VIP/PLATINUM loyalty tier discount quote"),
                createSpec(ExecutionBranch.QUOTE_PROMO_APPLIED, 30,
                        "Valid promo coupon (FLASH10/SUMMER20) applied to qualifying cart"),
                createSpec(ExecutionBranch.QUOTE_BULK_DISCOUNT, 25,
                        "Multi-unit bulk quantity break discount (quantity >= 5)"),
                createSpec(ExecutionBranch.QUOTE_PROMO_REJECTED, 15,
                        "Expired promo code or minimum spend threshold failure (422)"),

                // Inventory (80 / 1000 = 0.080)
                createSpec(ExecutionBranch.INVENTORY_IN_STOCK, 26,
                        "Inventory status lookup for SKU comfortably above scarcity threshold"),
                createSpec(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT, 16,
                        "Inventory status lookup triggering low-stock scarcity alert"),
                createSpec(ExecutionBranch.RESERVE_FULL, 18,
                        "Persistent stock reservation when full requested quantity is available"),
                createSpec(ExecutionBranch.RESERVE_PARTIAL_ALLOWED, 10,
                        "Partial stock reservation when allowPartial=true and stock is scarce"),
                createSpec(ExecutionBranch.RESERVE_OUT_OF_STOCK, 10,
                        "Stock reservation rejected with 409 Conflict when stock is exhausted"),

                // Orders (70 / 1000 = 0.070)
                createSpec(ExecutionBranch.ORDER_CREATED_STANDARD, 20,
                        "Standard transactional checkout persisting Order and OrderLines"),
                createSpec(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP, 12,
                        "VIP expedited priority checkout persisting loyalty points"),
                createSpec(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, 10,
                        "Duplicate Idempotency-Key checkout returning prior persisted order"),
                createSpec(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK, 7,
                        "Transactional checkout rolled back due to insufficient stock (409)"),
                createSpec(ExecutionBranch.ORDER_VALIDATION_ERROR, 6,
                        "Invalid order payload/quantity/payment token rejected with 400"),
                createSpec(ExecutionBranch.ORDER_FOUND, 10,
                        "Existing persisted order lookup by orderId"),
                createSpec(ExecutionBranch.ORDER_NOT_FOUND, 5,
                        "Missing orderId lookup returning 404 Not Found")
        );

        ORDERED_SCENARIOS = specs;
        EnumMap<ExecutionBranch, ScenarioSpec> byBranch = new EnumMap<>(ExecutionBranch.class);
        for (ScenarioSpec spec : specs) {
            ScenarioSpec previous = byBranch.put(spec.branch(), spec);
            if (previous != null) {
                throw new IllegalStateException("Duplicate ScenarioSpec for branch " + spec.branch());
            }
        }
        if (byBranch.size() != ExecutionBranch.values().length) {
            throw new IllegalStateException("BranchDistributionSpec must cover all ExecutionBranch constants");
        }
        SCENARIOS_BY_BRANCH = Collections.unmodifiableMap(byBranch);
    }

    private BranchDistributionSpec() {
    }

    private static ScenarioSpec createSpec(ExecutionBranch branch, int frequencyWeight, String summary) {
        double targetProbability = (double) frequencyWeight / FREQUENCY_SCALE;
        double domainWeight = branch.category().targetDomainWeight();
        double withinCategoryShare = targetProbability / domainWeight;
        return new ScenarioSpec(
                branch,
                branch.category(),
                frequencyWeight,
                targetProbability,
                withinCategoryShare,
                branch.httpMethod(),
                branch.endpointTemplate(),
                branch.expectedHttpStatus(),
                summary
        );
    }

    /**
     * Ordered list of all branch scenarios in deterministic order.
     */
    public static List<ScenarioSpec> orderedScenarios() {
        return ORDERED_SCENARIOS;
    }

    /**
     * Scenario metadata for a specific {@link ExecutionBranch}.
     */
    public static ScenarioSpec scenarioFor(ExecutionBranch branch) {
        Objects.requireNonNull(branch, "branch");
        return SCENARIOS_BY_BRANCH.get(branch);
    }

    /**
     * Target global execution probability in (0, 1) for a specific branch.
     */
    public static double targetProbability(ExecutionBranch branch) {
        return scenarioFor(branch).targetProbability();
    }

    /**
     * Integer frequency weight out of {@link #FREQUENCY_SCALE} (1000) for {@code jqwik} weighted generation.
     */
    public static int frequencyWeight(ExecutionBranch branch) {
        return scenarioFor(branch).frequencyWeight();
    }

    /**
     * Target domain-level probability shares (Catalog=0.70, Pricing=0.15, Inventory=0.08, Orders=0.07).
     */
    public static Map<BranchCategory, Double> targetDomainWeights() {
        return DOMAIN_WEIGHTS;
    }

    /**
     * Target per-branch probabilities summing to {@code 1.0}.
     */
    public static Map<ExecutionBranch, Double> targetBranchProbabilities() {
        EnumMap<ExecutionBranch, Double> probabilities = new EnumMap<>(ExecutionBranch.class);
        for (ScenarioSpec spec : ORDERED_SCENARIOS) {
            probabilities.put(spec.branch(), spec.targetProbability());
        }
        return Collections.unmodifiableMap(probabilities);
    }

    /**
     * Validates observed branch execution counts using default statistical tolerances
     * suitable for weighted property-based runs of several hundred to several thousand requests.
     */
    public static ValidationResult validateObservedCounts(Map<ExecutionBranch, ? extends Number> observedCounts) {
        return validateObservedCounts(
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
     * @param observedCounts          map of branch -> non-negative execution count
     * @param zScore                  normal-approximation Z multiplier for binomial standard error (e.g. 4.0)
     * @param absoluteRatioSlack      additional absolute ratio slack (e.g. 0.025 for +/-2.5%)
     * @param maxReducedChiSquare     maximum allowed {@code chiSquare / degreesOfFreedom}
     * @param requireEveryBranchHit   when true, requires every {@link ExecutionBranch} to be observed at least once
     */
    public static ValidationResult validateObservedCounts(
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

        EnumMap<ExecutionBranch, Long> counts = new EnumMap<>(ExecutionBranch.class);
        long totalSamples = 0L;
        for (Map.Entry<ExecutionBranch, ? extends Number> entry : observedCounts.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "observedCounts must not contain a null ExecutionBranch key");
        }
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            Number raw = observedCounts.get(branch);
            long count = extractValidCount(branch, raw);
            counts.put(branch, count);
            totalSamples = Math.addExact(totalSamples, count);
        }

        if (totalSamples <= 0L) {
            return new ValidationResult(
                    false,
                    0L,
                    Double.NaN,
                    ExecutionBranch.values().length - 1,
                    Double.NaN,
                    Map.of(),
                    List.of(),
                    List.of("Total observed sample count must be > 0, got 0")
            );
        }

        List<BranchEvaluation> evaluations = new ArrayList<>(ORDERED_SCENARIOS.size());
        List<String> violations = new ArrayList<>();
        EnumMap<BranchCategory, Long> categoryTotals = new EnumMap<>(BranchCategory.class);
        for (BranchCategory category : BranchCategory.values()) {
            categoryTotals.put(category, 0L);
        }

        double chiSquare = 0.0;
        for (ScenarioSpec spec : ORDERED_SCENARIOS) {
            ExecutionBranch branch = spec.branch();
            long observed = counts.get(branch);
            categoryTotals.merge(spec.category(), observed, Long::sum);

            double p = spec.targetProbability();
            double expected = totalSamples * p;
            double observedRatio = (double) observed / totalSamples;
            double stdErr = Math.sqrt(p * (1.0 - p) / totalSamples);
            double margin = zScore * stdErr + absoluteRatioSlack;
            double lower = Math.max(0.0, p - margin);
            double upper = Math.min(1.0, p + margin);

            double diff = observed - expected;
            double chiContribution = (diff * diff) / expected;
            chiSquare += chiContribution;

            boolean branchHitOk = !requireEveryBranchHit || observed > 0L;
            boolean ratioWithinBounds = observedRatio >= lower && observedRatio <= upper;
            boolean ok = branchHitOk && ratioWithinBounds;

            if (!branchHitOk) {
                violations.add("Branch " + branch + " had 0 executions (expected ~" + String.format("%.2f", expected) + ")");
            } else if (!ratioWithinBounds) {
                violations.add(String.format(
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

        EnumMap<BranchCategory, Double> categoryShares = new EnumMap<>(BranchCategory.class);
        for (BranchCategory category : BranchCategory.values()) {
            double observedShare = (double) categoryTotals.get(category) / totalSamples;
            categoryShares.put(category, observedShare);

            double targetShare = category.targetDomainWeight();
            double catStdErr = Math.sqrt(targetShare * (1.0 - targetShare) / totalSamples);
            double catMargin = zScore * catStdErr + absoluteRatioSlack;
            if (observedShare < Math.max(0.0, targetShare - catMargin)
                    || observedShare > Math.min(1.0, targetShare + catMargin)) {
                violations.add(String.format(
                        "Category %s share %.4f outside tolerance around target %.4f (+/- %.4f)",
                        category, observedShare, targetShare, catMargin
                ));
            }
        }

        int degreesOfFreedom = ORDERED_SCENARIOS.size() - 1;
        double reducedChiSquare = chiSquare / degreesOfFreedom;
        if (reducedChiSquare > maxReducedChiSquare) {
            violations.add(String.format(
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
                Collections.unmodifiableMap(categoryShares),
                Collections.unmodifiableList(evaluations),
                Collections.unmodifiableList(violations)
        );
    }

    private static long extractValidCount(ExecutionBranch branch, Number raw) {
        if (raw == null) {
            return 0L;
        }
        double asDouble = raw.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException("Non-finite count for branch " + branch + ": " + raw);
        }
        long count = raw.longValue();
        if (count < 0L || asDouble < 0.0) {
            throw new IllegalArgumentException("Negative count for branch " + branch + ": " + raw);
        }
        if ((raw instanceof Double || raw instanceof Float) && asDouble != (double) count) {
            throw new IllegalArgumentException("Non-integral or out-of-range count for branch " + branch + ": " + raw);
        }
        return count;
    }
}
