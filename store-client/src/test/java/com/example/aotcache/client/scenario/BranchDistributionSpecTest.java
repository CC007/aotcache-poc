package com.example.aotcache.client.scenario;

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
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class BranchDistributionSpecTest {

    private EnumMap<ExecutionBranch, Long> propertyObservedCounts;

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

        Map<BranchCategory, Double> domainWeights = BranchDistributionSpec.domainWeights();
        assertThat(domainWeights.get(BranchCategory.CATALOG)).isCloseTo(0.70, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.PRICING)).isCloseTo(0.15, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.INVENTORY)).isCloseTo(0.08, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.ORDERS)).isCloseTo(0.07, within(1e-9));

        double domainSum = domainWeights.values().stream().mapToDouble(Double::doubleValue).sum();
        assertThat(domainSum).isCloseTo(1.0, within(1e-9));

        for (BranchCategory category : BranchCategory.values()) {
            assertThat(BranchDistributionSpec.domainWeight(category))
                    .isCloseTo(domainWeights.get(category), within(1e-9));
        }

        List<ScenarioSpec> scenarios = BranchDistributionSpec.orderedScenarios();
        assertThat(scenarios).hasSize(22);
        List<BranchWeight> weights = BranchDistributionSpec.branchWeights();
        assertThat(weights).hasSize(22);

        int basisPointSum = scenarios.stream().mapToInt(ScenarioSpec::basisPoints).sum();
        assertThat(basisPointSum).isEqualTo(BranchDistributionSpec.BASIS_POINTS_SCALE);

        int mapBasisPointSum = BranchDistributionSpec.basisPointWeights().values().stream()
                .mapToInt(Integer::intValue)
                .sum();
        assertThat(mapBasisPointSum).isEqualTo(BranchDistributionSpec.BASIS_POINTS_SCALE);

        double branchProbabilitySum = scenarios.stream()
                .mapToDouble(ScenarioSpec::targetProbability)
                .sum();
        assertThat(branchProbabilitySum).isCloseTo(1.0, within(1e-9));

        Map<ExecutionBranch, Double> probabilities = BranchDistributionSpec.targetBranchProbabilities();
        assertThat(probabilities).hasSize(22);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            assertThat(BranchDistributionSpec.targetProbability(branch)).isGreaterThan(0.0);
            assertThat(BranchDistributionSpec.basisPoints(branch)).isGreaterThan(0);
            assertThat(probabilities.get(branch))
                    .isCloseTo(
                            (double) BranchDistributionSpec.basisPoints(branch)
                                    / BranchDistributionSpec.BASIS_POINTS_SCALE,
                            within(1e-12)
                    );
        }

        for (BranchCategory category : BranchCategory.values()) {
            double domainBranchSum = scenarios.stream()
                    .filter(s -> s.category() == category)
                    .mapToDouble(ScenarioSpec::targetProbability)
                    .sum();
            assertThat(domainBranchSum).isCloseTo(BranchDistributionSpec.domainWeight(category), within(1e-9));

            double withinShareSum = scenarios.stream()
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

        List<ExecutionBranch> seqA = BranchDistributionSpec.sampleSequence(600, 20270419L);
        List<ExecutionBranch> seqB = BranchDistributionSpec.sampleSequence(600, 20270419L);
        List<ExecutionBranch> seqFromSplittable = BranchDistributionSpec.sampleSequence(
                600, new SplittableRandom(20270419L)
        );
        List<ExecutionBranch> seqDifferentSeed = BranchDistributionSpec.sampleSequence(600, 99999999L);

        assertThat(seqA).hasSize(600);
        assertThat(seqA).containsExactlyElementsOf(seqB);
        assertThat(seqA).containsExactlyElementsOf(seqFromSplittable);
        assertThat(seqA).isNotEqualTo(seqDifferentSeed);

        List<BranchScenarioTemplate> javaRandomRun1 =
                BranchDistributionSpec.sampleScenarioSequence(200, new Random(777L));
        List<BranchScenarioTemplate> javaRandomRun2 =
                BranchDistributionSpec.sampleScenarioSequence(200, new Random(777L));
        assertThat(javaRandomRun1).containsExactlyElementsOf(javaRandomRun2);

        Map<ExecutionBranch, Long> counts = BranchDistributionValidator.countBranches(seqA);
        assertThat(counts).hasSize(22);
        assertThat(counts.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(600L);

        ValidationResult validation = BranchDistributionSpec.validateDistribution(counts);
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

        ObjectMapper mapper = ContractJson.mapper();
        EnumSet<ExecutionBranch> covered = EnumSet.noneOf(ExecutionBranch.class);
        Set<Class<?>> implementationClasses = new HashSet<>();

        for (ExecutionBranch branch : ExecutionBranch.values()) {
            BranchScenarioTemplate defaultTemplate = BranchDistributionSpec.templateFor(branch);
            BranchScenarioTemplate t0 = BranchDistributionSpec.templateFor(branch, 0);
            BranchScenarioTemplate t1 = BranchDistributionSpec.templateFor(branch, 1);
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
                String json = mapper.writeValueAsString(t0.requestBody());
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

        List<BranchScenarioTemplate> sampledTemplates = BranchDistributionSpec.sampleScenarioSequence(25, 12345L);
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
        for (int sampleSize : List.of(400, 600, 1_000)) {
            int passCount = 0;
            int totalRuns = 100;
            for (int run = 0; run < totalRuns; run++) {
                long seed = 10_000_000L + (sampleSize * 1_000L) + run;
                List<ExecutionBranch> sequence = BranchDistributionSpec.sampleSequence(sampleSize, seed);
                Map<ExecutionBranch, Long> counts = BranchDistributionSpec.countBranches(sequence);
                ValidationResult result = BranchDistributionValidator.validate(counts);
                if (result.passed()) {
                    passCount++;
                }
            }
            assertThat(passCount)
                    .withFailMessage("Sample size N=%d passed only %d/%d runs", sampleSize, passCount, totalRuns)
                    .isGreaterThanOrEqualTo(99);
        }
    }

    @Test
    void exactScaledCountsPassValidationWithZeroChiSquare() {
        EnumMap<ExecutionBranch, Long> exactCounts = new EnumMap<>(ExecutionBranch.class);
        for (ScenarioSpec spec : BranchDistributionSpec.orderedScenarios()) {
            exactCounts.put(spec.branch(), (long) spec.basisPoints());
        }

        ValidationResult result = BranchDistributionSpec.validateDistribution(exactCounts);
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
        ValidationResult emptyResult = BranchDistributionSpec.validateDistribution(Map.of());
        assertThat(emptyResult.passed()).isFalse();
        assertThat(emptyResult.totalSamples()).isZero();
        assertThatThrownBy(emptyResult::assertPassed)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Branch distribution validation failed");

        for (long perBranch : List.of(20L, 50L)) {
            EnumMap<ExecutionBranch, Long> uniform = new EnumMap<>(ExecutionBranch.class);
            for (ExecutionBranch branch : ExecutionBranch.values()) {
                uniform.put(branch, perBranch);
            }
            ValidationResult uniformResult = BranchDistributionSpec.validateDistribution(uniform);
            assertThat(uniformResult.passed()).isFalse();
            assertThat(uniformResult.reducedChiSquare())
                    .isGreaterThan(BranchDistributionValidator.DEFAULT_MAX_REDUCED_CHI_SQUARE);
            assertThat(uniformResult.violations()).isNotEmpty();
        }

        EnumMap<ExecutionBranch, Long> catalogOnly = new EnumMap<>(ExecutionBranch.class);
        catalogOnly.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 500L);
        catalogOnly.put(ExecutionBranch.CATALOG_FILTERED_SORTED, 300L);
        catalogOnly.put(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, 200L);
        ValidationResult catalogOnlyResult = BranchDistributionSpec.validateDistribution(catalogOnly);
        assertThat(catalogOnlyResult.passed()).isFalse();
        assertThat(catalogOnlyResult.violations()).isNotEmpty();

        EnumMap<ExecutionBranch, Long> missingRareAt1000 = new EnumMap<>(ExecutionBranch.class);
        for (ScenarioSpec spec : BranchDistributionSpec.orderedScenarios()) {
            missingRareAt1000.put(spec.branch(), spec.basisPoints() / 10L);
        }
        missingRareAt1000.put(ExecutionBranch.ORDER_VALIDATION_ERROR, 0L);
        missingRareAt1000.put(
                ExecutionBranch.ORDER_CREATED_STANDARD,
                missingRareAt1000.get(ExecutionBranch.ORDER_CREATED_STANDARD)
                        + BranchDistributionSpec.basisPoints(ExecutionBranch.ORDER_VALIDATION_ERROR) / 10L
        );
        ValidationResult missingResult = BranchDistributionSpec.validateDistribution(missingRareAt1000);
        assertThat(missingResult.passed()).isFalse();
        assertThat(missingResult.violations()).anyMatch(v -> v.contains("ORDER_VALIDATION_ERROR"));
    }

    @Test
    void nanNegativeAndNonFiniteParametersAndCountsAreRejected() {
        EnumMap<ExecutionBranch, Long> validCounts = new EnumMap<>(ExecutionBranch.class);
        for (ScenarioSpec spec : BranchDistributionSpec.orderedScenarios()) {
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

        EnumMap<ExecutionBranch, Number> nanCountMap = new EnumMap<>(ExecutionBranch.class);
        nanCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, Double.NaN);
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(nanCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-finite count");

        EnumMap<ExecutionBranch, Number> negativeCountMap = new EnumMap<>(ExecutionBranch.class);
        negativeCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, -5L);
        assertThatThrownBy(() -> BranchDistributionSpec.validateDistribution(negativeCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Negative count");

        EnumMap<ExecutionBranch, Number> fractionalMap = new EnumMap<>(ExecutionBranch.class);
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
        propertyObservedCounts.merge(branch, 1L, Long::sum);
    }

    @AfterProperty
    void verifyObservedDistribution() {
        if (propertyObservedCounts != null && !propertyObservedCounts.isEmpty()) {
            ValidationResult validation = BranchDistributionSpec.validateDistribution(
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
        Map<ExecutionBranch, Long> weightedCounts = BranchDistributionSpec.countBranches(
                BranchDistributionSpec.sampleSequence(sampleSize, seed)
        );
        ValidationResult weightedResult = BranchDistributionSpec.validateDistribution(weightedCounts);
        assertThat(weightedResult.passed())
                .withFailMessage("Weighted batch (N=%d, seed=%d) failed: %s",
                        sampleSize, seed, weightedResult.violations())
                .isTrue();

        EnumMap<ExecutionBranch, Long> uniformCounts = new EnumMap<>(ExecutionBranch.class);
        long base = sampleSize / ExecutionBranch.values().length;
        int remainder = sampleSize % ExecutionBranch.values().length;
        ExecutionBranch[] branches = ExecutionBranch.values();
        for (int i = 0; i < branches.length; i++) {
            uniformCounts.put(branches[i], base + (i < remainder ? 1L : 0L));
        }
        assertThat(BranchDistributionSpec.validateDistribution(uniformCounts).passed()).isFalse();
    }

    @Provide
    Arbitrary<ExecutionBranch> weightedBranch() {
        List<Tuple.Tuple2<Integer, Arbitrary<ExecutionBranch>>> frequencies = BranchDistributionSpec.orderedScenarios()
                .stream()
                .map(spec -> Tuple.of(spec.basisPoints(), Arbitraries.just(spec.branch())))
                .toList();
        return Arbitraries.frequencyOf(frequencies);
    }
}
