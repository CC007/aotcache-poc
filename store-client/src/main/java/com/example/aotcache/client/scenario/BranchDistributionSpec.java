package com.example.aotcache.client.scenario;

import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.client.utils.BranchDistributionValidator;
import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Single source of truth for expected workload distribution across all 22 {@link ExecutionBranch}
 * paths and deterministic seeded sequence sampling shared by {@code :integration-tests} and
 * {@code :perf-benchmark}.
 *
 * <p>Domain target shares:
 * <ul>
 *     <li>{@link BranchCategory#CATALOG}: {@code 0.70} (7,000 basis points)</li>
 *     <li>{@link BranchCategory#PRICING}: {@code 0.15} (1,500 basis points)</li>
 *     <li>{@link BranchCategory#INVENTORY}: {@code 0.08} (800 basis points)</li>
 *     <li>{@link BranchCategory#ORDERS}: {@code 0.07} (700 basis points)</li>
 * </ul>
 *
 * <p>Supporting record types ({@link ScenarioSpec}, {@link BranchWeight}, {@link BranchEvaluation},
 * {@link ValidationResult}) live in this {@code scenario} sub-package, while pure statistical
 * evaluation logic ({@link BranchDistributionValidator}) lives in {@code com.example.aotcache.client.utils}.
 */
public enum BranchDistributionSpec {
    ; // no instance

    public static final double CATALOG_WEIGHT = 0.70;
    public static final double PRICING_WEIGHT = 0.15;
    public static final double INVENTORY_WEIGHT = 0.08;
    public static final double ORDERS_WEIGHT = 0.07;

    /**
     * Basis-point integer scale ({@code 10,000 == 100.00%}) suitable directly for
     * {@code Arbitraries.frequencyOf(...)}.
     */
    public static final int BASIS_POINTS_SCALE = 10_000;

    private static final List<ScenarioSpec> ORDERED_SCENARIOS;
    private static final List<BranchWeight> BRANCH_WEIGHTS;
    private static final Map<ExecutionBranch, ScenarioSpec> SCENARIOS_BY_BRANCH;
    private static final Map<ExecutionBranch, Double> TARGET_BRANCH_PROBABILITIES;
    private static final Map<ExecutionBranch, Integer> BASIS_POINT_WEIGHTS;
    private static final Map<BranchCategory, Double> CATEGORY_WEIGHTS;
    private static final ExecutionBranch[] CUMULATIVE_BRANCHES;
    private static final int[] CUMULATIVE_BASIS_POINTS;

    static {
        var categoryMap = new EnumMap<BranchCategory, Double>(BranchCategory.class);
        categoryMap.put(BranchCategory.CATALOG, CATALOG_WEIGHT);
        categoryMap.put(BranchCategory.PRICING, PRICING_WEIGHT);
        categoryMap.put(BranchCategory.INVENTORY, INVENTORY_WEIGHT);
        categoryMap.put(BranchCategory.ORDERS, ORDERS_WEIGHT);
        CATEGORY_WEIGHTS = Collections.unmodifiableMap(categoryMap);

        var specs = List.of(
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
                createSpec(ExecutionBranch.ORDER_CREATED_STANDARD, 170,
                        "Standard transactional checkout persisting Order and OrderLines"),
                createSpec(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP, 110,
                        "VIP expedited priority checkout persisting loyalty points"),
                createSpec(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, 100,
                        "Duplicate Idempotency-Key checkout returning prior persisted order"),
                createSpec(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK, 80,
                        "Transactional checkout rolled back due to insufficient stock (409)"),
                createSpec(ExecutionBranch.ORDER_VALIDATION_ERROR, 80,
                        "Invalid order payload/quantity/payment token rejected with 400"),
                createSpec(ExecutionBranch.ORDER_FOUND, 110,
                        "Seeded order lookup returning 200 OK"),
                createSpec(ExecutionBranch.ORDER_NOT_FOUND, 50,
                        "Unknown order lookup returning 404 Not Found")
        );

        ORDERED_SCENARIOS = specs;

        var byBranch = new EnumMap<ExecutionBranch, ScenarioSpec>(ExecutionBranch.class);
        var probByBranch = new EnumMap<ExecutionBranch, Double>(ExecutionBranch.class);
        var bpByBranch = new EnumMap<ExecutionBranch, Integer>(ExecutionBranch.class);
        var weightRecords = new ArrayList<BranchWeight>(specs.size());

        var cumulativeBranches = new ExecutionBranch[specs.size()];
        var cumulativeBp = new int[specs.size()];

        for (var i = 0; i < specs.size(); i++) {
            var spec = specs.get(i);
            var previous = byBranch.put(spec.branch(), spec);
            if (previous != null) {
                throw new IllegalStateException("Duplicate ScenarioSpec for branch " + spec.branch());
            }
            probByBranch.put(spec.branch(), spec.targetProbability());
            bpByBranch.put(spec.branch(), spec.basisPoints());
            weightRecords.add(new BranchWeight(
                    spec.branch(),
                    spec.category(),
                    spec.basisPoints(),
                    spec.targetProbability(),
                    spec.withinCategoryShare()
            ));

            var priorBp = i == 0 ? 0 : cumulativeBp[i - 1];
            cumulativeBranches[i] = spec.branch();
            cumulativeBp[i] = priorBp + spec.basisPoints();
        }

        var runningBp = cumulativeBp[cumulativeBp.length - 1];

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

    private static ScenarioSpec createSpec(ExecutionBranch branch, int basisPoints, String summary) {
        var targetProbability = (double) basisPoints / BASIS_POINTS_SCALE;
        double categoryWeight = Objects.requireNonNull(CATEGORY_WEIGHTS.get(branch.category()));
        var withinCategoryShare = targetProbability / categoryWeight;
        return new ScenarioSpec(
                branch,
                branch.category(),
                basisPoints,
                targetProbability,
                withinCategoryShare,
                branch.httpMethod(),
                branch.endpointTemplate(),
                branch.expectedHttpStatus(),
                summary
        );
    }

    public static List<ScenarioSpec> orderedScenarios() {
        return ORDERED_SCENARIOS;
    }

    public static List<BranchWeight> branchWeights() {
        return BRANCH_WEIGHTS;
    }

    public static ScenarioSpec scenarioFor(ExecutionBranch branch) {
        Objects.requireNonNull(branch, "branch");
        return Objects.requireNonNull(SCENARIOS_BY_BRANCH.get(branch));
    }

    public static BranchScenarioTemplate templateFor(ExecutionBranch branch) {
        return BranchScenarioTemplate.forBranch(branch, 0);
    }

    public static BranchScenarioTemplate templateFor(ExecutionBranch branch, int sequenceIndex) {
        return BranchScenarioTemplate.forBranch(branch, sequenceIndex);
    }

    public static double targetProbability(ExecutionBranch branch) {
        return scenarioFor(branch).targetProbability();
    }

    public static int basisPoints(ExecutionBranch branch) {
        return scenarioFor(branch).basisPoints();
    }

    public static double domainWeight(BranchCategory category) {
        Objects.requireNonNull(category, "category");
        return Objects.requireNonNull(CATEGORY_WEIGHTS.get(category));
    }

    public static Map<BranchCategory, Double> domainWeights() {
        return CATEGORY_WEIGHTS;
    }

    public static Map<ExecutionBranch, Double> targetBranchProbabilities() {
        return TARGET_BRANCH_PROBABILITIES;
    }

    public static Map<ExecutionBranch, Integer> basisPointWeights() {
        return BASIS_POINT_WEIGHTS;
    }

    /**
     * Samples a single {@link ExecutionBranch} from {@code random} according to basis-point weights.
     */
    public static ExecutionBranch sampleBranch(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return selectByBasisPointRoll(random.nextInt(BASIS_POINTS_SCALE));
    }

    /**
     * Deterministically samples an ordered sequence of {@code count} {@link ExecutionBranch} values
     * weighted by {@link BranchDistributionSpec} using {@code random}.
     */
    public static List<ExecutionBranch> sampleSequence(int count, RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0, got: " + count);
        }
        if (count == 0) {
            return List.of();
        }
        var sequence = new ArrayList<ExecutionBranch>(count);
        for (var i = 0; i < count; i++) {
            sequence.add(sampleBranch(random));
        }
        return Collections.unmodifiableList(sequence);
    }

    /**
     * Deterministically samples an ordered sequence of {@code count} {@link ExecutionBranch} values
     * weighted by {@link BranchDistributionSpec} using the supplied {@code seed}.
     */
    public static List<ExecutionBranch> sampleSequence(int count, long seed) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0, got: " + count);
        }
        if (count == 0) {
            return List.of();
        }
        return sampleSequence(count, new SplittableRandom(seed));
    }

    /**
     * Deterministically samples an ordered sequence of {@code count} {@link BranchScenarioTemplate}
     * requests using {@code random}.
     */
    public static List<BranchScenarioTemplate> sampleScenarioSequence(int count, RandomGenerator random) {
        var branches = sampleSequence(count, random);
        var templates = new ArrayList<BranchScenarioTemplate>(branches.size());
        for (var i = 0; i < branches.size(); i++) {
            templates.add(BranchScenarioTemplate.forBranch(branches.get(i), i));
        }
        return Collections.unmodifiableList(templates);
    }

    /**
     * Deterministically samples an ordered sequence of {@code count} {@link BranchScenarioTemplate}
     * requests using the supplied {@code seed}.
     */
    public static List<BranchScenarioTemplate> sampleScenarioSequence(int count, long seed) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0, got: " + count);
        }
        if (count == 0) {
            return List.of();
        }
        return sampleScenarioSequence(count, new SplittableRandom(seed));
    }

    public static Map<ExecutionBranch, Long> countBranches(Iterable<ExecutionBranch> sequence) {
        return BranchDistributionValidator.countBranches(sequence);
    }

    public static ValidationResult validateDistribution(Map<ExecutionBranch, ? extends Number> observedCounts) {
        return BranchDistributionValidator.validate(observedCounts);
    }

    public static ValidationResult validateDistribution(
            Map<ExecutionBranch, ? extends Number> observedCounts,
            double zScore,
            double absoluteRatioSlack,
            double maxReducedChiSquare,
            boolean requireEveryBranchHit
    ) {
        return BranchDistributionValidator.validate(
                observedCounts,
                zScore,
                absoluteRatioSlack,
                maxReducedChiSquare,
                requireEveryBranchHit
        );
    }

    private static ExecutionBranch selectByBasisPointRoll(int roll) {
        for (var i = 0; i < CUMULATIVE_BASIS_POINTS.length; i++) {
            if (roll < CUMULATIVE_BASIS_POINTS[i]) {
                return CUMULATIVE_BRANCHES[i];
            }
        }
        return CUMULATIVE_BRANCHES[CUMULATIVE_BRANCHES.length - 1];
    }
}
