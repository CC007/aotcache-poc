package com.example.aotcache.client.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.client.scenario.template.CatalogScenarioTemplate;
import com.example.aotcache.client.scenario.template.InventoryScenarioTemplate;
import com.example.aotcache.client.scenario.template.OrderScenarioTemplate;
import com.example.aotcache.client.scenario.template.PricingQuoteScenarioTemplate;
import com.example.aotcache.client.utils.BranchDistributionValidator;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.SplittableRandom;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.EdgeCasesMode;
import net.jqwik.api.ForAll;
import net.jqwik.api.GenerationMode;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.ShrinkingMode;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.lifecycle.AfterProperty;
import net.jqwik.api.lifecycle.BeforeProperty;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class BranchDistributionSpecTest {

    private @Nullable EnumMap<ExecutionBranch, Long> propertyObservedCounts;

    @Test
    void assignsPositiveWeightsAcrossAll22BranchesAndExactDomainShares() {
        assertThat(BranchDistributionSpec.class.isEnum()).isTrue();
        assertThat(BranchDistributionSpec.values()).isEmpty();
        assertThat(BranchDistributionValidator.class.isEnum()).isTrue();
        assertThat(BranchDistributionValidator.values()).isEmpty();

        assertThat(ExecutionBranch.values()).hasSize(22);
        assertThat(BranchDistributionSpec.CATALOG_WEIGHT).isEqualTo(0.70);
        assertThat(BranchDistributionSpec.PRICING_WEIGHT).isEqualTo(0.15);
        assertThat(BranchDistributionSpec.INVENTORY_WEIGHT).isEqualTo(0.08);
        assertThat(BranchDistributionSpec.ORDERS_WEIGHT).isEqualTo(0.07);

        var domainWeights = BranchDistributionSpec.domainWeights();
        assertThat(domainWeights.get(BranchCategory.CATALOG)).isCloseTo(0.70, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.PRICING)).isCloseTo(0.15, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.INVENTORY)).isCloseTo(0.08, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.ORDERS)).isCloseTo(0.07, within(1e-9));

        var domainSum = domainWeights.values().stream().mapToDouble(Double::doubleValue).sum();
        assertThat(domainSum).isCloseTo(1.0, within(1e-9));

        for (var category : BranchCategory.values()) {
            assertThat(BranchDistributionSpec.domainWeight(category))
                    .isCloseTo(domainWeights.get(category), within(1e-9));
        }

        var scenarios = BranchDistributionSpec.orderedScenarios();
        assertThat(scenarios).hasSize(22);
        var weights = BranchDistributionSpec.branchWeights();
        assertThat(weights).hasSize(22);

        var basisPointSum = scenarios.stream().mapToInt(ScenarioSpec::basisPoints).sum();
        assertThat(basisPointSum).isEqualTo(BranchDistributionSpec.BASIS_POINTS_SCALE);

        var mapBasisPointSum = BranchDistributionSpec.basisPointWeights().values().stream()
                .mapToInt(Integer::intValue)
                .sum();
        assertThat(mapBasisPointSum).isEqualTo(BranchDistributionSpec.BASIS_POINTS_SCALE);

        var branchProbabilitySum = scenarios.stream()
                .mapToDouble(ScenarioSpec::targetProbability)
                .sum();
        assertThat(branchProbabilitySum).isCloseTo(1.0, within(1e-9));

        var probabilities = BranchDistributionSpec.targetBranchProbabilities();
        assertThat(probabilities).hasSize(22);
        for (var branch : ExecutionBranch.values()) {
            assertThat(BranchDistributionSpec.targetProbability(branch)).isGreaterThan(0.0);
            assertThat(BranchDistributionSpec.basisPoints(branch)).isGreaterThan(0);
            assertThat(probabilities.get(branch))
                    .isCloseTo(
                            (double) BranchDistributionSpec.basisPoints(branch)
                                    / BranchDistributionSpec.BASIS_POINTS_SCALE,
                            within(1e-12)
                    );
        }

        for (var category : BranchCategory.values()) {
            var domainBranchSum = scenarios.stream()
                    .filter(s -> s.category() == category)
                    .mapToDouble(ScenarioSpec::targetProbability)
                    .sum();
            assertThat(domainBranchSum).isCloseTo(BranchDistributionSpec.domainWeight(category), within(1e-9));

            var withinShareSum = scenarios.stream()
                    .filter(s -> s.category() == category)
                    .mapToDouble(ScenarioSpec::withinCategoryShare)
                    .sum();
            assertThat(withinShareSum).isCloseTo(1.0, within(1e-9));
        }
    }

    @Test
    void deterministicSeededSampleSequenceIsReproducibleAcrossSeedAndRandomGenerators() {
        assertThat(BranchDistributionSpec.sampleSequence(0, 42L)).isEmpty();
        assertThat(BranchDistributionSpec.sampleScenarioSequence(0, 42L)).isEmpty();
        assertThatThrownBy(() -> BranchDistributionSpec.sampleSequence(-1, 42L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BranchDistributionSpec.sampleScenarioSequence(-1, 42L))
                .isInstanceOf(IllegalArgumentException.class);

        var seqA = BranchDistributionSpec.sampleSequence(600, 20270419L);
        var seqB = BranchDistributionSpec.sampleSequence(600, 20270419L);
        var seqFromSplittable = BranchDistributionSpec.sampleSequence(
                600, new SplittableRandom(20270419L)
        );
        var seqDifferentSeed = BranchDistributionSpec.sampleSequence(600, 99999999L);

        assertThat(seqA).hasSize(600);
        assertThat(seqA).containsExactlyElementsOf(seqB);
        assertThat(seqA).containsExactlyElementsOf(seqFromSplittable);
        assertThat(seqA).isNotEqualTo(seqDifferentSeed);

        var javaRandomRun1 =
                BranchDistributionSpec.sampleScenarioSequence(200, new Random(777L));
        var javaRandomRun2 =
                BranchDistributionSpec.sampleScenarioSequence(200, new Random(777L));
        assertThat(javaRandomRun1).containsExactlyElementsOf(javaRandomRun2);

        var counts = BranchDistributionValidator.countBranches(seqA);
        assertThat(counts).hasSize(22);
        assertThat(counts.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(600L);

        var validation = BranchDistributionSpec.validateDistribution(counts);
        assertThat(validation.passed())
                .withFailMessage("Expected seeded sequence counts to pass validation, violations: %s", validation.violations())
                .isTrue();
        assertThatCode(validation::assertPassed).doesNotThrowAnyException();
    }

    @Test
    void scenarioTemplatesCoverEveryExecutionBranchWithSerializablePayloads() throws Exception {
        assertThat(BranchScenarioTemplate.class.isSealed()).isTrue();
        assertThat(BranchScenarioTemplate.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                CatalogScenarioTemplate.class,
                PricingQuoteScenarioTemplate.class,
                InventoryScenarioTemplate.class,
                OrderScenarioTemplate.class
        );
        assertThat(ApiPaths.orderById(BranchScenarioTemplate.SEED_ORDER_ID)).isEqualTo("/api/orders/ord-seed-001");
        assertThat(ApiPaths.orderById(BranchScenarioTemplate.SEED_MISSING_ORDER_ID)).isEqualTo("/api/orders/ord-missing-999");
        assertThatThrownBy(() -> BranchScenarioTemplate.forBranch(ExecutionBranch.CATALOG_FAST_HOT_LIST, -1))
                .isInstanceOf(IllegalArgumentException.class);

        var mapper = ContractJson.mapper();
        var covered = EnumSet.noneOf(ExecutionBranch.class);
        var implementationClasses = new HashSet<Class<?>>();

        for (var branch : ExecutionBranch.values()) {
            var defaultTemplate = BranchDistributionSpec.templateFor(branch);
            var t0 = BranchDistributionSpec.templateFor(branch, 0);
            var t1 = BranchDistributionSpec.templateFor(branch, 1);
            assertThat(defaultTemplate).isEqualTo(t0);
            assertThat(BranchScenarioTemplate.forBranch(branch)).isEqualTo(t0);

            covered.add(t0.branch());
            implementationClasses.add(t0.getClass());
            assertThat(t0.getClass().isRecord()).isTrue();

            switch (t0) {
                case CatalogScenarioTemplate ignored -> assertThat(branch.category()).isEqualTo(BranchCategory.CATALOG);
                case PricingQuoteScenarioTemplate ignored -> assertThat(branch.category()).isEqualTo(BranchCategory.PRICING);
                case InventoryScenarioTemplate ignored -> assertThat(branch.category()).isEqualTo(BranchCategory.INVENTORY);
                case OrderScenarioTemplate ignored -> assertThat(branch.category()).isEqualTo(BranchCategory.ORDERS);
            }

            assertThat(t0.category()).isEqualTo(branch.category());
            assertThat(t0.httpMethod()).isEqualTo(branch.httpMethod());
            assertThat(t0.expectedHttpStatus()).isEqualTo(branch.expectedHttpStatus());
            assertThat(t0.requestPath()).startsWith("/api/");
            assertThat(t0.description()).isNotBlank();

            if ("GET".equals(branch.httpMethod())) {
                assertThat(t0.hasRequestBody()).isFalse();
            } else {
                assertThat(t0.hasRequestBody()).isTrue();
                var json = mapper.writeValueAsString(t0.requestBody());
                assertThat(json).startsWith("{").endsWith("}");
            }

            if (branch == ExecutionBranch.ORDER_IDEMPOTENT_REPLAY) {
                assertThat(t0.headers().get(ApiHeaders.IDEMPOTENCY_KEY))
                        .isEqualTo(t1.headers().get(ApiHeaders.IDEMPOTENCY_KEY));
            } else if (branch.category() == BranchCategory.ORDERS && "POST".equals(branch.httpMethod())) {
                assertThat(t0.headers().get(ApiHeaders.IDEMPOTENCY_KEY))
                        .isNotEqualTo(t1.headers().get(ApiHeaders.IDEMPOTENCY_KEY));
            }
        }

        assertThat(covered).containsExactlyInAnyOrder(ExecutionBranch.values());
        assertThat(implementationClasses).hasSize(22);

        var sampledTemplates = BranchDistributionSpec.sampleScenarioSequence(25, 12345L);
        assertThat(sampledTemplates).hasSize(25);
        assertThat(sampledTemplates.stream().map(BranchScenarioTemplate::branch).toList())
                .containsExactlyElementsOf(BranchDistributionSpec.sampleSequence(25, 12345L));
    }

    @Test
    void orderLookupTemplatesUseSeededIdsWithoutBodiesOrIdempotencyHeaders() {
        var found = BranchDistributionSpec.templateFor(ExecutionBranch.ORDER_FOUND);
        var missing = BranchDistributionSpec.templateFor(ExecutionBranch.ORDER_NOT_FOUND);
        assertThat(found.requestPath()).isEqualTo("/api/orders/ord-seed-001");
        assertThat(missing.requestPath()).isEqualTo("/api/orders/ord-missing-999");
        for (var template : List.of(found, missing)) {
            assertThat(template.httpMethod()).isEqualTo("GET");
            assertThat(template.headers()).isEmpty();
            assertThat(template.hasRequestBody()).isFalse();
        }
        assertThat(found.expectedHttpStatus()).isEqualTo(200);
        assertThat(missing.expectedHttpStatus()).isEqualTo(404);
    }

    @Test
    void statisticalValidatorRemainsStableAcross100SeededSimulationsAtFiniteSampleSizes() {
        for (var sampleSize : List.of(400, 600, 1_000)) {
            var totalRuns = 100;
            var passCount = countPassingRuns(sampleSize, totalRuns);
            assertThat(passCount)
                    .withFailMessage("Sample size N=%d passed only %d/%d runs", sampleSize, passCount, totalRuns)
                    .isGreaterThanOrEqualTo(99);
        }
    }

    private static int countPassingRuns(int sampleSize, int totalRuns) {
        return (int) java.util.stream.IntStream.range(0, totalRuns)
                .filter(run -> {
                    var seed = 10_000_000L + (sampleSize * 1_000L) + run;
                    var sequence = BranchDistributionSpec.sampleSequence(sampleSize, seed);
                    var counts = BranchDistributionSpec.countBranches(sequence);
                    return BranchDistributionValidator.validate(counts).passed();
                })
                .count();
    }

    @Test
    void exactScaledCountsPassValidationWithZeroChiSquare() {
        var exactCounts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var spec : BranchDistributionSpec.orderedScenarios()) {
            exactCounts.put(spec.branch(), (long) spec.basisPoints());
        }

        var result = BranchDistributionSpec.validateDistribution(exactCounts);
        assertThat(result.passed()).isTrue();
        assertThat(result.totalSamples()).isEqualTo(10_000L);
        assertThat(result.chiSquareStatistic()).isCloseTo(0.0, within(1e-9));
        assertThat(result.violations()).isEmpty();
        assertThat(result.evaluations()).hasSize(22).allMatch(BranchEvaluation::withinBounds);
        assertThat(result.observedCategoryShares().get(BranchCategory.CATALOG)).isCloseTo(0.70, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.PRICING)).isCloseTo(0.15, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.INVENTORY)).isCloseTo(0.08, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.ORDERS)).isCloseTo(0.07, within(1e-9));
    }

    @Test
    void uniformSkewedEmptyAndMissingBranchDistributionsAreRejected() {
        var emptyResult = BranchDistributionSpec.validateDistribution(Map.of());
        assertThat(emptyResult.passed()).isFalse();
        assertThat(emptyResult.totalSamples()).isZero();
        assertThatThrownBy(emptyResult::assertPassed)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Branch distribution validation failed");

        for (var perBranch : List.of(20L, 50L)) {
            var uniform = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
            for (var branch : ExecutionBranch.values()) {
                uniform.put(branch, perBranch);
            }
            var uniformResult = BranchDistributionSpec.validateDistribution(uniform);
            assertThat(uniformResult.passed()).isFalse();
            assertThat(uniformResult.reducedChiSquare())
                    .isGreaterThan(BranchDistributionValidator.DEFAULT_MAX_REDUCED_CHI_SQUARE);
            assertThat(uniformResult.violations()).isNotEmpty();
        }

        var catalogOnly = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        catalogOnly.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 500L);
        catalogOnly.put(ExecutionBranch.CATALOG_FILTERED_SORTED, 300L);
        catalogOnly.put(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, 200L);
        var catalogOnlyResult = BranchDistributionSpec.validateDistribution(catalogOnly);
        assertThat(catalogOnlyResult.passed()).isFalse();
        assertThat(catalogOnlyResult.violations()).isNotEmpty();

        var missingRareAt1000 = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var spec : BranchDistributionSpec.orderedScenarios()) {
            missingRareAt1000.put(spec.branch(), spec.basisPoints() / 10L);
        }
        missingRareAt1000.put(ExecutionBranch.ORDER_VALIDATION_ERROR, 0L);
        missingRareAt1000.put(
                ExecutionBranch.ORDER_CREATED_STANDARD,
<<<<<<< HEAD
                missingRareAt1000.get(ExecutionBranch.ORDER_CREATED_STANDARD)
                        + BranchDistributionSpec.basisPoints(ExecutionBranch.ORDER_VALIDATION_ERROR) / 10L
=======
                Objects.requireNonNull(missingRareAt1000.get(ExecutionBranch.ORDER_CREATED_STANDARD)) + 10L
>>>>>>> 2150675 (Enforce JSpecify nullability and var/mutability rules across store-db-setup and store-client)
        );
        var missingResult = BranchDistributionSpec.validateDistribution(missingRareAt1000);
        assertThat(missingResult.passed()).isFalse();
        assertThat(missingResult.violations()).anyMatch(v -> v.contains("ORDER_VALIDATION_ERROR"));
    }

    @Test
    void nanNegativeAndNonFiniteParametersAndCountsAreRejected() {
        var validCounts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        for (var spec : BranchDistributionSpec.orderedScenarios()) {
            validCounts.put(spec.branch(), (long) spec.basisPoints());
        }

        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(
                validCounts, Double.NaN, 0.015, 2.75, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zScore");
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(
                validCounts, Double.POSITIVE_INFINITY, 0.015, 2.75, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zScore");

        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(
                validCounts, 4.0, Double.NaN, 2.75, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("absoluteRatioSlack");
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(
                validCounts, 4.0, -0.01, 2.75, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("absoluteRatioSlack");

        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(
                validCounts, 4.0, 0.015, Double.NaN, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxReducedChiSquare");

        var nanCountMap = new EnumMap<ExecutionBranch, Number>(ExecutionBranch.class);
        nanCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, Double.NaN);
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(nanCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-finite count");

        var negativeCountMap = new EnumMap<ExecutionBranch, Number>(ExecutionBranch.class);
        negativeCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, -5L);
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(negativeCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Negative count");

        var fractionalMap = new EnumMap<ExecutionBranch, Number>(ExecutionBranch.class);
        fractionalMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 12.5);
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(fractionalMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-integral");
    }

    @BeforeProperty
    void resetCounts() {
        propertyObservedCounts = new EnumMap<>(ExecutionBranch.class);
    }

    @Property(
            tries = 1_000,
            seed = "27012027",
            generation = GenerationMode.RANDOMIZED,
            edgeCases = EdgeCasesMode.NONE,
            shrinking = ShrinkingMode.OFF
    )
    void jqwikWeightedFrequencyStreamMatchesTargetDistribution(
            @ForAll("weightedBranch") ExecutionBranch branch
    ) {
        assertThat(branch).isNotNull();
        Objects.requireNonNull(propertyObservedCounts).merge(branch, 1L, Long::sum);
    }

    @AfterProperty
    void verifyObservedDistribution() {
        if (propertyObservedCounts != null && !propertyObservedCounts.isEmpty()) {
            var validation = BranchDistributionSpec.validateDistribution(
                    propertyObservedCounts
            );
            assertThat(validation.passed())
                    .withFailMessage("Expected jqwik weighted tries to satisfy BranchDistributionSpec, violations: %s",
                            validation.violations())
                    .isTrue();
        }
    }

    @Property(tries = 25, seed = "90210", shrinking = ShrinkingMode.OFF)
    void jqwikSampledWeightedBatchesPassValidationAndUniformBatchesFail(
            @ForAll @IntRange(min = 500, max = 1_000) int sampleSize,
            @ForAll long seed
    ) {
        var weightedCounts = BranchDistributionSpec.countBranches(
                BranchDistributionSpec.sampleSequence(sampleSize, seed)
        );
        var weightedResult = BranchDistributionSpec.validateDistribution(weightedCounts);
        assertThat(weightedResult.passed())
                .withFailMessage("Weighted batch (N=%d, seed=%d) failed: %s",
                        sampleSize, seed, weightedResult.violations())
                .isTrue();

        var uniformCounts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
        long base = sampleSize / ExecutionBranch.values().length;
        var remainder = sampleSize % ExecutionBranch.values().length;
        var branches = ExecutionBranch.values();
        for (var i = 0; i < branches.length; i++) {
            uniformCounts.put(branches[i], base + (i < remainder ? 1L : 0L));
        }
        assertThat(BranchDistributionSpec.validateDistribution(uniformCounts).passed()).isFalse();
    }

    @Provide
    Arbitrary<ExecutionBranch> weightedBranch() {
        var frequencies = BranchDistributionSpec.orderedScenarios()
                .stream()
                .map(spec -> Tuple.of(spec.basisPoints(), Arbitraries.just(spec.branch())))
                .toList();
        return Arbitraries.frequencyOf(frequencies);
    }
}
