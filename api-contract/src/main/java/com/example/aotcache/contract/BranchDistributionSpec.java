package com.example.aotcache.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Single source of truth for expected workload distribution across all 20 {@link ExecutionBranch}
 * paths, deterministic seeded sequence sampling, scenario request templates, and statistical
 * ratio validation shared by {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Domain target shares:
 * <ul>
 *     <li>{@link BranchDomain#CATALOG}: {@code 0.70} (7,000 basis points)</li>
 *     <li>{@link BranchDomain#PRICING}: {@code 0.15} (1,500 basis points)</li>
 *     <li>{@link BranchDomain#INVENTORY}: {@code 0.08} (800 basis points)</li>
 *     <li>{@link BranchDomain#ORDERS}: {@code 0.07} (700 basis points)</li>
 * </ul>
 */
public final class BranchDistributionSpec {

    public static final double CATALOG_WEIGHT = 0.70;
    public static final double PRICING_WEIGHT = 0.15;
    public static final double INVENTORY_WEIGHT = 0.08;
    public static final double ORDERS_WEIGHT = 0.07;

    /**
     * Basis-point integer scale ({@code 10,000 == 100.00%}) suitable directly for
     * {@code Arbitraries.frequencyOf(...)}.
     */
    public static final int BASIS_POINTS_SCALE = 10_000;

    /**
     * Alias for {@link #BASIS_POINTS_SCALE} providing exact integer frequency weights.
     */
    public static final int FREQUENCY_SCALE = BASIS_POINTS_SCALE;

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
     * Descriptor for an ordered traffic scenario and its target execution probability.
     */
    public record ScenarioSpec(
            ExecutionBranch branch,
            BranchDomain domain,
            BranchCategory category,
            int basisPoints,
            int frequencyWeight,
            double targetProbability,
            double withinDomainShare,
            String httpMethod,
            String endpointTemplate,
            int expectedHttpStatus,
            String scenarioSummary
    ) {
        public ScenarioSpec {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(domain, "domain");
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
            if (!Double.isFinite(withinDomainShare) || withinDomainShare <= 0.0 || withinDomainShare > 1.0) {
                throw new IllegalArgumentException("withinDomainShare must be finite and in (0, 1]");
            }
        }

        /**
         * Compatibility constructor matching category-based callers.
         */
        public ScenarioSpec(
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
            this(
                    branch,
                    category == null ? null : BranchDomain.fromCategory(category),
                    category,
                    frequencyWeight,
                    frequencyWeight,
                    targetProbability,
                    withinCategoryShare,
                    httpMethod,
                    endpointTemplate,
                    expectedHttpStatus,
                    scenarioSummary
            );
        }

        public double withinCategoryShare() {
            return withinDomainShare;
        }
    }

    /**
     * Compact weight record pairing an {@link ExecutionBranch} with its normalized probability
     * and integer basis-point weight.
     */
    public record BranchWeight(
            ExecutionBranch branch,
            BranchDomain domain,
            int basisPoints,
            double probability,
            double domainShare
    ) {
        public BranchWeight {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(domain, "domain");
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
     * Aggregate statistical validation result across all 20 branches and all 4 domains.
     */
    public record ValidationResult(
            boolean passed,
            long totalSamples,
            double chiSquareStatistic,
            int degreesOfFreedom,
            double reducedChiSquare,
            Map<BranchDomain, Double> observedDomainShares,
            Map<BranchCategory, Double> observedCategoryShares,
            List<BranchEvaluation> evaluations,
            List<String> violations
    ) {
        public boolean isValid() {
            return passed;
        }
    }

    private static final List<ScenarioSpec> ORDERED_SCENARIOS;
    private static final List<BranchWeight> BRANCH_WEIGHTS;
    private static final Map<ExecutionBranch, ScenarioSpec> SCENARIOS_BY_BRANCH;
    private static final Map<ExecutionBranch, Double> TARGET_BRANCH_PROBABILITIES;
    private static final Map<ExecutionBranch, Integer> BASIS_POINT_WEIGHTS;
    private static final Map<BranchDomain, Double> DOMAIN_WEIGHTS;
    private static final Map<BranchCategory, Double> CATEGORY_WEIGHTS;
    private static final ExecutionBranch[] CUMULATIVE_BRANCHES;
    private static final int[] CUMULATIVE_BASIS_POINTS;

    static {
        EnumMap<BranchDomain, Double> domainMap = new EnumMap<>(BranchDomain.class);
        domainMap.put(BranchDomain.CATALOG, CATALOG_WEIGHT);
        domainMap.put(BranchDomain.PRICING, PRICING_WEIGHT);
        domainMap.put(BranchDomain.INVENTORY, INVENTORY_WEIGHT);
        domainMap.put(BranchDomain.ORDERS, ORDERS_WEIGHT);
        DOMAIN_WEIGHTS = Collections.unmodifiableMap(domainMap);

        EnumMap<BranchCategory, Double> categoryMap = new EnumMap<>(BranchCategory.class);
        for (BranchDomain domain : BranchDomain.values()) {
            categoryMap.put(domain.toCategory(), domainMap.get(domain));
        }
        CATEGORY_WEIGHTS = Collections.unmodifiableMap(categoryMap);

        List<ScenarioSpec> specs = List.of(
                // 1. Catalog Domain: 7,000 / 10,000 = 0.7000
                createSpec(ExecutionBranch.CATALOG_FAST_HOT_LIST, 2_600,
                        "Unfiltered featured/hot products fast catalog query"),
                createSpec(ExecutionBranch.CATALOG_FILTERED_SORTED, 2_000,
                        "Filtered category + price range query with explicit sort"),
                createSpec(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, 1_600,
                        "Active SKU product detail lookup with stock summary"),
                createSpec(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, 450,
                        "Discontinued SKU lookup returning replacement SKU suggestions"),
                createSpec(ExecutionBranch.PRODUCT_NOT_FOUND, 350,
                        "Unknown SKU lookup returning 404 Not Found"),

                // 2. Pricing Quote Domain: 1,500 / 10,000 = 0.1500
                createSpec(ExecutionBranch.QUOTE_STANDARD, 450,
                        "Standard customer tier quote with baseline tax and shipping"),
                createSpec(ExecutionBranch.QUOTE_VIP_TIER, 350,
                        "VIP/PLATINUM loyalty tier discount quote"),
                createSpec(ExecutionBranch.QUOTE_PROMO_APPLIED, 300,
                        "Valid promo coupon (FLASH10/SUMMER20) applied to qualifying cart"),
                createSpec(ExecutionBranch.QUOTE_BULK_DISCOUNT, 250,
                        "Multi-unit bulk quantity break discount (quantity >= 5)"),
                createSpec(ExecutionBranch.QUOTE_PROMO_REJECTED, 150,
                        "Expired promo code or minimum spend threshold failure (422)"),

                // 3. Inventory Domain: 800 / 10,000 = 0.0800
                createSpec(ExecutionBranch.INVENTORY_IN_STOCK, 240,
                        "Inventory status lookup for SKU comfortably above scarcity threshold"),
                createSpec(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT, 160,
                        "Inventory status lookup triggering low-stock scarcity alert"),
                createSpec(ExecutionBranch.RESERVE_FULL, 180,
                        "Persistent stock reservation when full requested quantity is available"),
                createSpec(ExecutionBranch.RESERVE_PARTIAL_ALLOWED, 110,
                        "Partial stock reservation when allowPartial=true and stock is scarce"),
                createSpec(ExecutionBranch.RESERVE_OUT_OF_STOCK, 110,
                        "Stock reservation rejected with 409 Conflict when stock is exhausted"),

                // 4. Orders Domain: 700 / 10,000 = 0.0700
                createSpec(ExecutionBranch.ORDER_CREATED_STANDARD, 220,
                        "Standard transactional checkout persisting Order and OrderLines"),
                createSpec(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP, 150,
                        "VIP expedited priority checkout persisting loyalty points"),
                createSpec(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, 130,
                        "Duplicate Idempotency-Key checkout returning prior persisted order"),
                createSpec(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK, 100,
                        "Transactional checkout rolled back due to insufficient stock (409)"),
                createSpec(ExecutionBranch.ORDER_VALIDATION_ERROR, 100,
                        "Invalid order payload/quantity/payment token rejected with 400")
        );

        ORDERED_SCENARIOS = specs;

        EnumMap<ExecutionBranch, ScenarioSpec> byBranch = new EnumMap<>(ExecutionBranch.class);
        EnumMap<ExecutionBranch, Double> probByBranch = new EnumMap<>(ExecutionBranch.class);
        EnumMap<ExecutionBranch, Integer> bpByBranch = new EnumMap<>(ExecutionBranch.class);
        List<BranchWeight> weightRecords = new ArrayList<>(specs.size());

        ExecutionBranch[] cumulativeBranches = new ExecutionBranch[specs.size()];
        int[] cumulativeBp = new int[specs.size()];
        int runningBp = 0;

        for (int i = 0; i < specs.size(); i++) {
            ScenarioSpec spec = specs.get(i);
            ScenarioSpec previous = byBranch.put(spec.branch(), spec);
            if (previous != null) {
                throw new IllegalStateException("Duplicate ScenarioSpec for branch " + spec.branch());
            }
            probByBranch.put(spec.branch(), spec.targetProbability());
            bpByBranch.put(spec.branch(), spec.basisPoints());
            weightRecords.add(new BranchWeight(
                    spec.branch(),
                    spec.domain(),
                    spec.basisPoints(),
                    spec.targetProbability(),
                    spec.withinDomainShare()
            ));

            runningBp += spec.basisPoints();
            cumulativeBranches[i] = spec.branch();
            cumulativeBp[i] = runningBp;
        }

        if (byBranch.size() != ExecutionBranch.values().length) {
            throw new IllegalStateException("BranchDistributionSpec must cover all ExecutionBranch constants");
        }
        if (runningBp != BASIS_POINTS_SCALE) {
            throw new IllegalStateException(
                    "Total basis points must equal " + BASIS_POINTS_SCALE + ", got " + runningBp);
        }

        SCENARIOS_BY_BRANCH = Collections.unmodifiableMap(byBranch);
        TARGET_BRANCH_PROBABILITIES = Collections.unmodifiableMap(probByBranch);
        BASIS_POINT_WEIGHTS = Collections.unmodifiableMap(bpByBranch);
        BRANCH_WEIGHTS = Collections.unmodifiableList(weightRecords);
        CUMULATIVE_BRANCHES = cumulativeBranches;
        CUMULATIVE_BASIS_POINTS = cumulativeBp;
    }

    private BranchDistributionSpec() {
    }

    private static ScenarioSpec createSpec(ExecutionBranch branch, int basisPoints, String summary) {
        double targetProbability = (double) basisPoints / BASIS_POINTS_SCALE;
        double domainWeight = DOMAIN_WEIGHTS.get(branch.domain());
        double withinDomainShare = targetProbability / domainWeight;
        return new ScenarioSpec(
                branch,
                branch.domain(),
                branch.category(),
                basisPoints,
                basisPoints,
                targetProbability,
                withinDomainShare,
                branch.httpMethod(),
                branch.endpointTemplate(),
                branch.expectedHttpStatus(),
                summary
        );
    }

    /**
     * Ordered list of all 20 branch scenario specs in deterministic order.
     */
    public static List<ScenarioSpec> orderedScenarios() {
        return ORDERED_SCENARIOS;
    }

    /**
     * Ordered list of compact {@link BranchWeight} entries across all 20 branches.
     */
    public static List<BranchWeight> branchWeights() {
        return BRANCH_WEIGHTS;
    }

    /**
     * Scenario metadata for a specific {@link ExecutionBranch}.
     */
    public static ScenarioSpec scenarioFor(ExecutionBranch branch) {
        Objects.requireNonNull(branch, "branch");
        return SCENARIOS_BY_BRANCH.get(branch);
    }

    /**
     * Deterministic request template for a specific {@link ExecutionBranch} at index 0.
     */
    public static BranchScenarioTemplate templateFor(ExecutionBranch branch) {
        return BranchScenarioTemplate.forBranch(branch, 0);
    }

    /**
     * Deterministic request template for a specific {@link ExecutionBranch} at {@code sequenceIndex}.
     */
    public static BranchScenarioTemplate templateFor(ExecutionBranch branch, int sequenceIndex) {
        return BranchScenarioTemplate.forBranch(branch, sequenceIndex);
    }

    /**
     * Generates a reproducible sequence of {@link BranchScenarioTemplate} requests sampled
     * according to {@link BranchDistributionSpec} weights for the given seed.
     */
    public static List<BranchScenarioTemplate> sampleScenarioSequence(int count, long seed) {
        List<ExecutionBranch> branches = sampleSequence(count, seed);
        List<BranchScenarioTemplate> templates = new ArrayList<>(branches.size());
        for (int i = 0; i < branches.size(); i++) {
            templates.add(BranchScenarioTemplate.forBranch(branches.get(i), i));
        }
        return Collections.unmodifiableList(templates);
    }

    /**
     * Target global execution probability in {@code (0, 1)} for a specific branch.
     */
    public static double targetProbability(ExecutionBranch branch) {
        return scenarioFor(branch).targetProbability();
    }

    /**
     * Alias for {@link #targetProbability(ExecutionBranch)}.
     */
    public static double weightFor(ExecutionBranch branch) {
        return targetProbability(branch);
    }

    /**
     * Integer frequency weight out of {@link #BASIS_POINTS_SCALE} ({@code 10,000}) suitable
     * directly for {@code Arbitraries.frequencyOf(...)}.
     */
    public static int frequencyWeight(ExecutionBranch branch) {
        return scenarioFor(branch).frequencyWeight();
    }

    /**
     * Basis-point weight out of {@link #BASIS_POINTS_SCALE} ({@code 10,000}) for {@code branch}.
     */
    public static int basisPoints(ExecutionBranch branch) {
        return scenarioFor(branch).basisPoints();
    }

    /**
     * Target domain probability weight ({@code CATALOG=0.70}, {@code PRICING=0.15},
     * {@code INVENTORY=0.08}, {@code ORDERS=0.07}).
     */
    public static double domainWeight(BranchDomain domain) {
        Objects.requireNonNull(domain, "domain");
        return DOMAIN_WEIGHTS.get(domain);
    }

    /**
     * Target domain-level probability shares keyed by {@link BranchDomain}.
     */
    public static Map<BranchDomain, Double> domainWeights() {
        return DOMAIN_WEIGHTS;
    }

    /**
     * Target domain-level probability shares keyed by {@link BranchCategory}.
     */
    public static Map<BranchCategory, Double> targetDomainWeights() {
        return CATEGORY_WEIGHTS;
    }

    /**
     * Target per-branch normalized probabilities summing to {@code 1.0}.
     */
    public static Map<ExecutionBranch, Double> targetBranchProbabilities() {
        return TARGET_BRANCH_PROBABILITIES;
    }

    /**
     * Unmodifiable map of integer frequency weights (basis points summing to {@code 10,000})
     * keyed by {@link ExecutionBranch}, directly consumable by {@code jqwik}.
     */
    public static Map<ExecutionBranch, Integer> frequencyWeights() {
        return BASIS_POINT_WEIGHTS;
    }

    /**
     * Alias for {@link #frequencyWeights()}.
     */
    public static Map<ExecutionBranch, Integer> basisPointWeights() {
        return BASIS_POINT_WEIGHTS;
    }

    /**
     * Deterministically samples an ordered sequence of {@code count} {@link ExecutionBranch} values
     * weighted by {@link BranchDistributionSpec} using the supplied {@code seed}.
     *
     * @param count number of branch calls to sample (must be {@code >= 0})
     * @param seed  deterministic PRNG seed
     * @return unmodifiable list of {@code count} sampled branches
     */
    public static List<ExecutionBranch> sampleSequence(int count, long seed) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0, got: " + count);
        }
        if (count == 0) {
            return List.of();
        }
        SplittableRandom random = new SplittableRandom(seed);
        List<ExecutionBranch> sequence = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int roll = random.nextInt(BASIS_POINTS_SCALE);
            sequence.add(selectByBasisPointRoll(roll));
        }
        return Collections.unmodifiableList(sequence);
    }

    /**
     * Tallies branch occurrence counts for a sequence of observed {@link ExecutionBranch} executions.
     */
    public static Map<ExecutionBranch, Long> countBranches(Iterable<ExecutionBranch> sequence) {
        Objects.requireNonNull(sequence, "sequence");
        EnumMap<ExecutionBranch, Long> counts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            counts.put(branch, 0L);
        }
        for (ExecutionBranch branch : sequence) {
            Objects.requireNonNull(branch, "sequence must not contain null ExecutionBranch elements");
            counts.merge(branch, 1L, Long::sum);
        }
        return Collections.unmodifiableMap(counts);
    }

    private static ExecutionBranch selectByBasisPointRoll(int roll) {
        for (int i = 0; i < CUMULATIVE_BASIS_POINTS.length; i++) {
            if (roll < CUMULATIVE_BASIS_POINTS[i]) {
                return CUMULATIVE_BRANCHES[i];
            }
        }
        return CUMULATIVE_BRANCHES[CUMULATIVE_BRANCHES.length - 1];
    }

    /**
     * Primary statistical distribution validator verifying observed branch execution counts
     * against {@link BranchDistributionSpec} using both per-branch/per-domain binomial confidence
     * bands (with continuity correction and finite-sample floor) and Pearson's chi-squared
     * goodness-of-fit test.
     */
    public static ValidationResult validateDistribution(Map<ExecutionBranch, ? extends Number> counts) {
        return validateObservedCounts(counts);
    }

    /**
     * Validates observed branch execution counts using default statistical tolerances
     * calibrated for weighted runs from {@code N = 400} through tens of thousands of requests.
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
     * <p>Per-branch tolerance uses a continuity-corrected normal/binomial band
     * {@code margin = max(zScore * sqrt(p * (1 - p) / N) + 0.5 / N, absoluteRatioSlack)},
     * ensuring rare (~1%) branches at moderate sample sizes ({@code N = 400..1000}) do not
     * flake due to integer count discretization while Pearson's chi-squared goodness-of-fit
     * statistic enforces global fidelity across all 20 branches.
     *
     * @param observedCounts          map of branch -> non-negative execution count
     * @param zScore                  normal-approximation Z multiplier for binomial standard error (e.g. 4.0)
     * @param absoluteRatioSlack      minimum ratio margin floor (e.g. 0.015 for +/-1.5%)
     * @param maxReducedChiSquare     maximum allowed {@code chiSquare / degreesOfFreedom}
     * @param requireEveryBranchHit   when true, requires branches whose expected count is at least
     *                                {@code 8.0} (or all branches when {@code N >= 800}) to be observed {@code >= 1}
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

        int degreesOfFreedom = ORDERED_SCENARIOS.size() - 1;
        if (totalSamples <= 0L) {
            return new ValidationResult(
                    false,
                    0L,
                    Double.NaN,
                    degreesOfFreedom,
                    Double.NaN,
                    Map.of(),
                    Map.of(),
                    List.of(),
                    List.of("Total observed sample count must be > 0, got 0")
            );
        }

        List<BranchEvaluation> evaluations = new ArrayList<>(ORDERED_SCENARIOS.size());
        List<String> violations = new ArrayList<>();
        EnumMap<BranchDomain, Long> domainTotals = new EnumMap<>(BranchDomain.class);
        for (BranchDomain domain : BranchDomain.values()) {
            domainTotals.put(domain, 0L);
        }

        double continuityCorrection = 0.5 / totalSamples;
        double chiSquare = 0.0;

        for (ScenarioSpec spec : ORDERED_SCENARIOS) {
            ExecutionBranch branch = spec.branch();
            long observed = counts.get(branch);
            domainTotals.merge(spec.domain(), observed, Long::sum);

            double p = spec.targetProbability();
            double expected = totalSamples * p;
            double observedRatio = (double) observed / totalSamples;
            double stdErr = Math.sqrt(p * (1.0 - p) / totalSamples);

            // Continuity-corrected binomial band with minimum floor for rare ~1% sub-branches.
            double binomialBand = zScore * stdErr + continuityCorrection;
            double margin = Math.max(binomialBand, absoluteRatioSlack) + (0.25 * absoluteRatioSlack);
            double lower = Math.max(0.0, p - margin);
            double upper = Math.min(1.0, p + margin);

            // Yates-style small-expected continuity handling when expected < 5 in finite samples.
            double absDiff = Math.abs(observed - expected);
            double adjustedDiff = expected < 5.0 ? Math.max(0.0, absDiff - 0.5) : absDiff;
            double chiContribution = (adjustedDiff * adjustedDiff) / expected;
            chiSquare += chiContribution;

            boolean mustBePositive = requireEveryBranchHit
                    && expected >= MIN_EXPECTED_COUNT_FOR_NON_ZERO_REQUIREMENT;
            boolean branchHitOk = !mustBePositive || observed > 0L;
            boolean ratioWithinBounds = observedRatio >= lower && observedRatio <= upper;
            boolean ok = branchHitOk && ratioWithinBounds;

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

        EnumMap<BranchDomain, Double> domainShares = new EnumMap<>(BranchDomain.class);
        EnumMap<BranchCategory, Double> categoryShares = new EnumMap<>(BranchCategory.class);

        for (BranchDomain domain : BranchDomain.values()) {
            double observedShare = (double) domainTotals.get(domain) / totalSamples;
            domainShares.put(domain, observedShare);
            categoryShares.put(domain.toCategory(), observedShare);

            double targetShare = DOMAIN_WEIGHTS.get(domain);
            double domainStdErr = Math.sqrt(targetShare * (1.0 - targetShare) / totalSamples);
            double domainMargin = Math.max(zScore * domainStdErr + continuityCorrection, absoluteRatioSlack);
            if (observedShare < Math.max(0.0, targetShare - domainMargin)
                    || observedShare > Math.min(1.0, targetShare + domainMargin)) {
                violations.add(String.format(
                        Locale.ROOT,
                        "Domain %s share %.4f outside tolerance around target %.4f (+/- %.4f)",
                        domain, observedShare, targetShare, domainMargin
                ));
            }
        }

        double reducedChiSquare = chiSquare / degreesOfFreedom;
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
                Collections.unmodifiableMap(domainShares),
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
