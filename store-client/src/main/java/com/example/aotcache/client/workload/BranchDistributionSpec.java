package com.example.aotcache.client.workload;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Single source of truth for retail API workload traffic weights across all 20 {@link ExecutionBranch}
 * values, deterministic seeded sequence generation, and statistical goodness-of-fit validation.
 *
 * <p>Canonical domain weights:
 * <ul>
 *   <li>{@link BranchCategory#CATALOG}: {@code 0.70} (70%)</li>
 *   <li>{@link BranchCategory#PRICING}: {@code 0.15} (15%)</li>
 *   <li>{@link BranchCategory#INVENTORY}: {@code 0.08} (8%)</li>
 *   <li>{@link BranchCategory#ORDERS}: {@code 0.07} (7%)</li>
 * </ul>
 */
public final class BranchDistributionSpec {

    public static final double PROBABILITY_SUM_EPSILON = 1e-9;

    public static final double CANONICAL_CATALOG_WEIGHT = 0.70;
    public static final double CANONICAL_PRICING_WEIGHT = 0.15;
    public static final double CANONICAL_INVENTORY_WEIGHT = 0.08;
    public static final double CANONICAL_ORDERS_WEIGHT = 0.07;

    public static final double DEFAULT_SIGNIFICANCE_LEVEL = 0.001;
    public static final double DEFAULT_Z_SCORE_TOLERANCE = 4.0;
    public static final double DEFAULT_MIN_ABSOLUTE_RATIO_SLACK = 0.015;
    public static final int DEFAULT_FREQUENCY_SCALE = 1_000;

    private static final double MIN_CHI_SQUARED_EXPECTED_CELL = 5.0;

    private static final BranchDistributionSpec CANONICAL = createCanonical();

    private final Map<ExecutionBranch, Double> branchProbabilities;
    private final Map<BranchCategory, Double> categoryProbabilities;
    private final ExecutionBranch[] orderedBranches;
    private final double[] cumulativeProbabilities;

    private BranchDistributionSpec(Map<ExecutionBranch, Double> probabilities) {
        Objects.requireNonNull(probabilities, "probabilities");
        ExecutionBranch[] allBranches = ExecutionBranch.values();
        EnumMap<ExecutionBranch, Double> branchMap = new EnumMap<>(ExecutionBranch.class);
        EnumMap<BranchCategory, Double> categoryMap = new EnumMap<>(BranchCategory.class);
        for (BranchCategory category : BranchCategory.values()) {
            categoryMap.put(category, 0.0);
        }

        double total = 0.0;
        for (ExecutionBranch branch : allBranches) {
            Double weight = probabilities.get(branch);
            if (weight == null) {
                throw new IllegalArgumentException("Missing probability weight for branch: " + branch);
            }
            if (!Double.isFinite(weight) || weight <= 0.0) {
                throw new IllegalArgumentException(
                        "Probability weight for branch " + branch + " must be finite and strictly > 0, got: " + weight);
            }
            branchMap.put(branch, weight);
            categoryMap.merge(branch.category(), weight, Double::sum);
            total += weight;
        }

        if (Math.abs(total - 1.0) > PROBABILITY_SUM_EPSILON) {
            throw new IllegalArgumentException(
                    "Branch probabilities must sum to 1.0 within " + PROBABILITY_SUM_EPSILON + ", got: " + total);
        }

        this.branchProbabilities = Collections.unmodifiableMap(branchMap);
        this.categoryProbabilities = Collections.unmodifiableMap(categoryMap);
        this.orderedBranches = allBranches.clone();
        this.cumulativeProbabilities = new double[this.orderedBranches.length];

        double cumulative = 0.0;
        for (int i = 0; i < this.orderedBranches.length; i++) {
            cumulative += branchMap.get(this.orderedBranches[i]);
            this.cumulativeProbabilities[i] = cumulative;
        }
        // Clamp final entry to exact 1.0 to guard against IEEE-754 rounding near 1.0 - ulp
        this.cumulativeProbabilities[this.cumulativeProbabilities.length - 1] = 1.0;
    }

    /**
     * Returns the canonical retail store workload distribution (Catalog 70%, Pricing 15%, Inventory 8%, Orders 7%).
     */
    public static BranchDistributionSpec canonical() {
        return CANONICAL;
    }

    /**
     * Creates a validated custom distribution across all 20 {@link ExecutionBranch} values.
     */
    public static BranchDistributionSpec of(Map<ExecutionBranch, Double> probabilities) {
        return new BranchDistributionSpec(probabilities);
    }

    public Map<ExecutionBranch, Double> probabilities() {
        return branchProbabilities;
    }

    public double probabilityOf(ExecutionBranch branch) {
        Objects.requireNonNull(branch, "branch");
        return branchProbabilities.get(branch);
    }

    public Map<BranchCategory, Double> categoryProbabilities() {
        return categoryProbabilities;
    }

    public double categoryProbability(BranchCategory category) {
        Objects.requireNonNull(category, "category");
        return categoryProbabilities.get(category);
    }

    /**
     * Converts branch probabilities into strictly positive integer frequencies scaled by {@code scale}
     * (e.g., {@code scale = 1000} yields exact integer weights summing to {@code 1000} for canonical weights),
     * suitable for {@code jqwik}'s {@code Arbitraries.frequencyOf(...)}.
     */
    public Map<ExecutionBranch, Integer> integerFrequencies(int scale) {
        if (scale < orderedBranches.length) {
            throw new IllegalArgumentException(
                    "scale must be >= " + orderedBranches.length + " to keep all branches positive: " + scale);
        }
        EnumMap<ExecutionBranch, Integer> result = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : orderedBranches) {
            int freq = Math.max(1, (int) Math.round(branchProbabilities.get(branch) * scale));
            result.put(branch, freq);
        }
        return Collections.unmodifiableMap(result);
    }

    public Map<ExecutionBranch, Integer> canonicalIntegerFrequencies() {
        return integerFrequencies(DEFAULT_FREQUENCY_SCALE);
    }

    /**
     * Samples a single {@link ExecutionBranch} from {@code random} according to cumulative probabilities.
     */
    public ExecutionBranch sampleBranch(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        double u = random.nextDouble();
        int idx = Arrays.binarySearch(cumulativeProbabilities, u);
        if (idx < 0) {
            idx = -idx - 1;
        } else {
            // If u hits an exact cumulative boundary, advance if preceding zero-width isn't possible (all weights > 0)
            while (idx > 0 && cumulativeProbabilities[idx - 1] == u) {
                idx--;
            }
        }
        if (idx >= orderedBranches.length) {
            idx = orderedBranches.length - 1;
        }
        return orderedBranches[idx];
    }

    /**
     * Samples a deterministic sequence of {@code count} {@link ExecutionBranch} values using {@code seed}.
     */
    public List<ExecutionBranch> sampleBranches(long seed, int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0: " + count);
        }
        SplittableRandom random = new SplittableRandom(seed);
        List<ExecutionBranch> sequence = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            sequence.add(sampleBranch(random));
        }
        return Collections.unmodifiableList(sequence);
    }

    /**
     * Samples a single {@link SampledBranchScenario} from {@code random} at {@code sequenceNumber}.
     */
    public SampledBranchScenario sampleScenario(RandomGenerator random, long sequenceNumber) {
        Objects.requireNonNull(random, "random");
        if (sequenceNumber < 0) {
            throw new IllegalArgumentException("sequenceNumber must be >= 0: " + sequenceNumber);
        }
        ExecutionBranch branch = sampleBranch(random);
        BranchScenarioTemplate template = BranchScenarioTemplate.forBranch(branch);
        ScenarioRequest request = template.createRequest(random, sequenceNumber);
        return new SampledBranchScenario(sequenceNumber, branch, template, request);
    }

    /**
     * Generates a repeatable sequence of {@code count} weighted {@link SampledBranchScenario} requests
     * using {@link SplittableRandom} initialized with {@code seed}.
     */
    public List<SampledBranchScenario> sampleScenarioSequence(long seed, int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0: " + count);
        }
        SplittableRandom random = new SplittableRandom(seed);
        List<SampledBranchScenario> scenarios = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            scenarios.add(sampleScenario(random, i));
        }
        return Collections.unmodifiableList(scenarios);
    }

    /**
     * Tallies observed {@link ExecutionBranch} occurrences into an immutable {@link Map}.
     */
    public static Map<ExecutionBranch, Long> countBranches(Collection<ExecutionBranch> observedBranches) {
        Objects.requireNonNull(observedBranches, "observedBranches");
        EnumMap<ExecutionBranch, Long> counts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            counts.put(branch, 0L);
        }
        for (ExecutionBranch branch : observedBranches) {
            Objects.requireNonNull(branch, "observedBranches element must not be null");
            counts.merge(branch, 1L, Long::sum);
        }
        return Collections.unmodifiableMap(counts);
    }

    /**
     * Validates observed {@link ExecutionBranch} sequence against this distribution using default
     * statistical parameters ({@code zScore = 4.0}, {@code minAbsoluteSlack = 0.015}, {@code alpha = 0.001}).
     */
    public DistributionValidationResult validateSequence(Collection<ExecutionBranch> observedBranches) {
        return validateCounts(countBranches(observedBranches));
    }

    /**
     * Validates observed {@link ExecutionBranch} counts against this distribution using default
     * statistical parameters ({@code zScore = 4.0}, {@code minAbsoluteSlack = 0.015}, {@code alpha = 0.001}).
     */
    public DistributionValidationResult validateCounts(Map<ExecutionBranch, ? extends Number> observedCounts) {
        return validateCounts(
                observedCounts,
                DEFAULT_Z_SCORE_TOLERANCE,
                DEFAULT_MIN_ABSOLUTE_RATIO_SLACK,
                DEFAULT_SIGNIFICANCE_LEVEL
        );
    }

    /**
     * Validates observed {@link ExecutionBranch} counts against expected probabilities via:
     * <ol>
     *   <li>Per-branch binomial standard-error tolerance bounds:
     *       {@code |p_hat - p| <= zScore * sqrt(p * (1 - p) / n) + minAbsoluteRatioSlack}</li>
     *   <li>Per-category domain standard-error tolerance bounds with the same formula</li>
     *   <li>Pearson's chi-squared goodness-of-fit test (pooling cells whose expected count is {@code < 5.0}
     *       so small-sample tests remain statistically well-calibrated) against {@code significanceLevel}</li>
     * </ol>
     */
    public DistributionValidationResult validateCounts(
            Map<ExecutionBranch, ? extends Number> observedCounts,
            double zScoreTolerance,
            double minAbsoluteRatioSlack,
            double significanceLevel
    ) {
        Objects.requireNonNull(observedCounts, "observedCounts");
        if (!Double.isFinite(zScoreTolerance) || zScoreTolerance <= 0.0) {
            throw new IllegalArgumentException("zScoreTolerance must be finite and > 0: " + zScoreTolerance);
        }
        if (!Double.isFinite(minAbsoluteRatioSlack) || minAbsoluteRatioSlack < 0.0) {
            throw new IllegalArgumentException("minAbsoluteRatioSlack must be finite and >= 0: " + minAbsoluteRatioSlack);
        }
        if (!Double.isFinite(significanceLevel) || significanceLevel <= 0.0 || significanceLevel >= 1.0) {
            throw new IllegalArgumentException("significanceLevel must be in (0, 1): " + significanceLevel);
        }

        EnumMap<ExecutionBranch, Long> sanitizedCounts = new EnumMap<>(ExecutionBranch.class);
        EnumMap<BranchCategory, Long> categoryCounts = new EnumMap<>(BranchCategory.class);
        for (BranchCategory category : BranchCategory.values()) {
            categoryCounts.put(category, 0L);
        }

        long total = 0L;
        for (ExecutionBranch branch : orderedBranches) {
            Number raw = observedCounts.get(branch);
            long count = raw == null ? 0L : raw.longValue();
            if (count < 0L) {
                throw new IllegalArgumentException("Observed count for " + branch + " must be >= 0: " + count);
            }
            sanitizedCounts.put(branch, count);
            categoryCounts.merge(branch.category(), count, Long::sum);
            total += count;
        }

        List<String> violations = new ArrayList<>();
        EnumMap<ExecutionBranch, DistributionValidationResult.BranchRatioDeviation> deviations =
                new EnumMap<>(ExecutionBranch.class);
        EnumMap<BranchCategory, Double> observedCategoryRatios = new EnumMap<>(BranchCategory.class);

        if (total == 0L) {
            violations.add("Total observed sample count must be > 0");
            for (ExecutionBranch branch : orderedBranches) {
                double expectedProb = branchProbabilities.get(branch);
                deviations.put(branch, new DistributionValidationResult.BranchRatioDeviation(
                        branch, 0L, 0.0, 0.0, expectedProb, expectedProb, minAbsoluteRatioSlack, false
                ));
            }
            for (BranchCategory category : BranchCategory.values()) {
                observedCategoryRatios.put(category, 0.0);
            }
            return new DistributionValidationResult(
                    false, 0L, Double.NaN, 0, 0.0, significanceLevel, deviations, observedCategoryRatios, violations
            );
        }

        for (ExecutionBranch branch : orderedBranches) {
            long count = sanitizedCounts.get(branch);
            double expectedProb = branchProbabilities.get(branch);
            double expectedCount = expectedProb * total;
            double observedRatio = (double) count / total;
            double stdError = Math.sqrt(expectedProb * (1.0 - expectedProb) / total);
            double maxError = zScoreTolerance * stdError + minAbsoluteRatioSlack;
            double absError = Math.abs(observedRatio - expectedProb);
            boolean within = absError <= maxError + 1e-12;

            deviations.put(branch, new DistributionValidationResult.BranchRatioDeviation(
                    branch,
                    count,
                    expectedCount,
                    observedRatio,
                    expectedProb,
                    absError,
                    maxError,
                    within
            ));

            if (!within) {
                violations.add(String.format(
                        "Branch %s ratio %.4f outside expected %.4f +/- %.4f (count=%d, expected=%.1f)",
                        branch.name(), observedRatio, expectedProb, maxError, count, expectedCount
                ));
            }
        }

        for (BranchCategory category : BranchCategory.values()) {
            long catCount = categoryCounts.get(category);
            double expectedCatProb = categoryProbabilities.get(category);
            double observedCatRatio = (double) catCount / total;
            observedCategoryRatios.put(category, observedCatRatio);

            double stdError = Math.sqrt(expectedCatProb * (1.0 - expectedCatProb) / total);
            double maxError = zScoreTolerance * stdError + minAbsoluteRatioSlack;
            double absError = Math.abs(observedCatRatio - expectedCatProb);
            if (absError > maxError + 1e-12) {
                violations.add(String.format(
                        "Category %s ratio %.4f outside expected %.4f +/- %.4f (count=%d)",
                        category.name(), observedCatRatio, expectedCatProb, maxError, catCount
                ));
            }
        }

        ChiSquaredComputation chiSquared = computeChiSquaredGoodnessOfFit(sanitizedCounts, total);
        if (chiSquared.degreesOfFreedom() > 0 && chiSquared.pValue() < significanceLevel) {
            violations.add(String.format(
                    "Chi-squared goodness-of-fit rejected: chi2=%.4f, df=%d, p=%.6g < alpha=%.6g",
                    chiSquared.statistic(), chiSquared.degreesOfFreedom(), chiSquared.pValue(), significanceLevel
            ));
        }

        return new DistributionValidationResult(
                violations.isEmpty(),
                total,
                chiSquared.statistic(),
                chiSquared.degreesOfFreedom(),
                chiSquared.pValue(),
                significanceLevel,
                deviations,
                observedCategoryRatios,
                violations
        );
    }

    /**
     * Computes Pearson's chi-squared statistic and upper-tail p-value for {@code observedCounts},
     * pooling cells with expected frequency {@code < 5.0} so asymptotic chi-squared approximations hold.
     */
    private ChiSquaredComputation computeChiSquaredGoodnessOfFit(
            Map<ExecutionBranch, Long> observedCounts,
            long total
    ) {
        List< double[] > activeBins = new ArrayList<>(orderedBranches.length);
        double pooledObserved = 0.0;
        double pooledExpected = 0.0;

        for (ExecutionBranch branch : orderedBranches) {
            double obs = observedCounts.get(branch);
            double exp = branchProbabilities.get(branch) * total;
            if (exp < MIN_CHI_SQUARED_EXPECTED_CELL) {
                pooledObserved += obs;
                pooledExpected += exp;
            } else {
                activeBins.add(new double[]{obs, exp});
            }
        }

        if (pooledExpected > 0.0) {
            if (pooledExpected < MIN_CHI_SQUARED_EXPECTED_CELL && !activeBins.isEmpty()) {
                double[] lastBin = activeBins.get(activeBins.size() - 1);
                lastBin[0] += pooledObserved;
                lastBin[1] += pooledExpected;
            } else {
                activeBins.add(new double[]{pooledObserved, pooledExpected});
            }
        }

        if (activeBins.size() <= 1) {
            return new ChiSquaredComputation(0.0, 0, 1.0);
        }

        double chi2 = 0.0;
        for (double[] bin : activeBins) {
            double diff = bin[0] - bin[1];
            chi2 += (diff * diff) / bin[1];
        }
        int df = activeBins.size() - 1;
        double pValue = chiSquaredUpperTailProbability(chi2, df);
        return new ChiSquaredComputation(chi2, df, pValue);
    }

    /**
     * Upper-tail p-value {@code P(X >= chiSquared)} for a chi-squared distribution with {@code degreesOfFreedom}
     * via the regularized upper incomplete gamma function {@code Q(df / 2, chiSquared / 2)}.
     */
    public static double chiSquaredUpperTailProbability(double chiSquared, int degreesOfFreedom) {
        if (degreesOfFreedom <= 0) {
            throw new IllegalArgumentException("degreesOfFreedom must be > 0: " + degreesOfFreedom);
        }
        if (!Double.isFinite(chiSquared) || chiSquared <= 0.0) {
            return 1.0;
        }
        return regularizedGammaQ(0.5 * degreesOfFreedom, 0.5 * chiSquared);
    }

    private static double regularizedGammaQ(double a, double x) {
        if (x <= 0.0) {
            return 1.0;
        }
        if (x < a + 1.0) {
            return Math.max(0.0, Math.min(1.0, 1.0 - regularizedGammaPSeries(a, x)));
        }
        return Math.max(0.0, Math.min(1.0, regularizedGammaQContinuedFraction(a, x)));
    }

    private static double regularizedGammaPSeries(double a, double x) {
        int maxIterations = 500;
        double epsilon = 1e-14;
        double ap = a;
        double sum = 1.0 / a;
        double term = sum;
        for (int n = 1; n <= maxIterations; n++) {
            ap += 1.0;
            term *= x / ap;
            sum += term;
            if (Math.abs(term) < Math.abs(sum) * epsilon) {
                break;
            }
        }
        double logPrefactor = -x + a * Math.log(x) - logGamma(a);
        return sum * Math.exp(logPrefactor);
    }

    private static double regularizedGammaQContinuedFraction(double a, double x) {
        int maxIterations = 500;
        double epsilon = 1e-14;
        double tiny = 1e-300;

        double b = x + 1.0 - a;
        double c = 1.0 / tiny;
        double d = 1.0 / b;
        double h = d;

        for (int i = 1; i <= maxIterations; i++) {
            double an = -i * (i - a);
            b += 2.0;
            d = an * d + b;
            if (Math.abs(d) < tiny) {
                d = tiny;
            }
            c = b + an / c;
            if (Math.abs(c) < tiny) {
                c = tiny;
            }
            d = 1.0 / d;
            double delta = d * c;
            h *= delta;
            if (Math.abs(delta - 1.0) < epsilon) {
                break;
            }
        }

        double logPrefactor = -x + a * Math.log(x) - logGamma(a);
        return Math.exp(logPrefactor) * h;
    }

    /**
     * Lanczos approximation (g=7, n=9) for {@code ln(Gamma(z))}.
     */
    private static double logGamma(double z) {
        final double[] coefficients = {
                0.99999999999980993,
                676.5203681218851,
                -1259.1392167224028,
                771.32342877765313,
                -176.61502916214059,
                12.507343278686905,
                -0.13857109526572012,
                9.9843695780195716e-6,
                1.5056327351493116e-7
        };
        double x = coefficients[0];
        for (int i = 1; i < coefficients.length; i++) {
            x += coefficients[i] / (z + i - 1.0);
        }
        double t = z + 6.5;
        return 0.5 * Math.log(2.0 * Math.PI) + (z - 0.5) * Math.log(t) - t + Math.log(x);
    }

    private static BranchDistributionSpec createCanonical() {
        EnumMap<ExecutionBranch, Double> weights = new EnumMap<>(ExecutionBranch.class);

        // 1. Catalog Domain = 0.70 (70%)
        weights.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 0.34);
        weights.put(ExecutionBranch.CATALOG_FILTERED_SORTED, 0.16);
        weights.put(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, 0.14);
        weights.put(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, 0.03);
        weights.put(ExecutionBranch.PRODUCT_NOT_FOUND, 0.03);

        // 2. Pricing Quote Domain = 0.15 (15%)
        weights.put(ExecutionBranch.QUOTE_STANDARD, 0.060);
        weights.put(ExecutionBranch.QUOTE_VIP_TIER, 0.030);
        weights.put(ExecutionBranch.QUOTE_PROMO_APPLIED, 0.025);
        weights.put(ExecutionBranch.QUOTE_BULK_DISCOUNT, 0.020);
        weights.put(ExecutionBranch.QUOTE_PROMO_REJECTED, 0.015);

        // 3. Inventory Domain = 0.08 (8%)
        weights.put(ExecutionBranch.INVENTORY_IN_STOCK, 0.035);
        weights.put(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT, 0.015);
        weights.put(ExecutionBranch.RESERVE_FULL, 0.015);
        weights.put(ExecutionBranch.RESERVE_PARTIAL_ALLOWED, 0.008);
        weights.put(ExecutionBranch.RESERVE_OUT_OF_STOCK, 0.007);

        // 4. Orders Domain = 0.07 (7%)
        weights.put(ExecutionBranch.ORDER_CREATED_STANDARD, 0.028);
        weights.put(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP, 0.014);
        weights.put(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, 0.012);
        weights.put(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK, 0.008);
        weights.put(ExecutionBranch.ORDER_VALIDATION_ERROR, 0.008);

        return new BranchDistributionSpec(weights);
    }

    private record ChiSquaredComputation(
            double statistic,
            int degreesOfFreedom,
            double pValue
    ) {
    }
}
