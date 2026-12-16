package com.example.aotcache.contract;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.EdgeCasesMode;
import net.jqwik.api.ForAll;
import net.jqwik.api.GenerationMode;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.ShrinkingMode;
import net.jqwik.api.Tuple;
import net.jqwik.api.lifecycle.AfterProperty;
import net.jqwik.api.lifecycle.BeforeProperty;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class BranchDistributionSpecTest {

    private EnumMap<ExecutionBranch, Integer> propertyObservedCounts;

    @Test
    void domainAndBranchProbabilitiesSumToUnity() {
        Map<BranchCategory, Double> domainWeights = BranchDistributionSpec.targetDomainWeights();
        assertThat(domainWeights.get(BranchCategory.CATALOG)).isCloseTo(0.70, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.PRICING)).isCloseTo(0.15, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.INVENTORY)).isCloseTo(0.08, within(1e-9));
        assertThat(domainWeights.get(BranchCategory.ORDERS)).isCloseTo(0.07, within(1e-9));

        double domainSum = domainWeights.values().stream().mapToDouble(Double::doubleValue).sum();
        assertThat(domainSum).isCloseTo(1.0, within(1e-9));

        List<BranchDistributionSpec.ScenarioSpec> scenarios = BranchDistributionSpec.orderedScenarios();
        assertThat(scenarios).hasSize(ExecutionBranch.values().length);

        int weightSum = scenarios.stream().mapToInt(BranchDistributionSpec.ScenarioSpec::frequencyWeight).sum();
        assertThat(weightSum).isEqualTo(BranchDistributionSpec.FREQUENCY_SCALE);

        double branchProbabilitySum = scenarios.stream()
                .mapToDouble(BranchDistributionSpec.ScenarioSpec::targetProbability)
                .sum();
        assertThat(branchProbabilitySum).isCloseTo(1.0, within(1e-9));

        Map<ExecutionBranch, Double> targetMap = BranchDistributionSpec.targetBranchProbabilities();
        assertThat(targetMap).hasSize(ExecutionBranch.values().length);

        for (BranchCategory category : BranchCategory.values()) {
            double categoryBranchSum = scenarios.stream()
                    .filter(s -> s.category() == category)
                    .mapToDouble(BranchDistributionSpec.ScenarioSpec::targetProbability)
                    .sum();
            assertThat(categoryBranchSum).isCloseTo(category.targetDomainWeight(), within(1e-9));

            double withinShareSum = scenarios.stream()
                    .filter(s -> s.category() == category)
                    .mapToDouble(BranchDistributionSpec.ScenarioSpec::withinCategoryShare)
                    .sum();
            assertThat(withinShareSum).isCloseTo(1.0, within(1e-9));
        }
    }

    @Test
    void exactScaledCountsPassValidationWithZeroChiSquare() {
        EnumMap<ExecutionBranch, Long> exactCounts = new EnumMap<>(ExecutionBranch.class);
        for (BranchDistributionSpec.ScenarioSpec spec : BranchDistributionSpec.orderedScenarios()) {
            exactCounts.put(spec.branch(), spec.frequencyWeight() * 2L);
        }

        BranchDistributionSpec.ValidationResult result = BranchDistributionSpec.validateObservedCounts(exactCounts);
        assertThat(result.passed()).isTrue();
        assertThat(result.totalSamples()).isEqualTo(2_000L);
        assertThat(result.chiSquareStatistic()).isCloseTo(0.0, within(1e-9));
        assertThat(result.violations()).isEmpty();
        assertThat(result.observedCategoryShares().get(BranchCategory.CATALOG)).isCloseTo(0.70, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.PRICING)).isCloseTo(0.15, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.INVENTORY)).isCloseTo(0.08, within(1e-9));
        assertThat(result.observedCategoryShares().get(BranchCategory.ORDERS)).isCloseTo(0.07, within(1e-9));
    }

    @Test
    void skewedCountsEmptyCountsAndMissingBranchesAreRejected() {
        BranchDistributionSpec.ValidationResult emptyResult = BranchDistributionSpec.validateObservedCounts(Map.of());
        assertThat(emptyResult.passed()).isFalse();
        assertThat(emptyResult.totalSamples()).isZero();

        EnumMap<ExecutionBranch, Integer> skewed = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            skewed.put(branch, 50);
        }
        skewed.put(ExecutionBranch.ORDER_VALIDATION_ERROR, 0);

        BranchDistributionSpec.ValidationResult result = BranchDistributionSpec.validateObservedCounts(skewed);
        assertThat(result.passed()).isFalse();
        assertThat(result.violations()).isNotEmpty();
        assertThat(result.violations()).anyMatch(v -> v.contains("ORDER_VALIDATION_ERROR"));
    }

    @Test
    void nanAndNonFiniteParametersAndCountsAreRejected() {
        EnumMap<ExecutionBranch, Long> validCounts = new EnumMap<>(ExecutionBranch.class);
        for (BranchDistributionSpec.ScenarioSpec spec : BranchDistributionSpec.orderedScenarios()) {
            validCounts.put(spec.branch(), (long) spec.frequencyWeight());
        }

        // NaN and non-finite zScore
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, Double.NaN, 0.025, 4.5, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zScore");
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, Double.POSITIVE_INFINITY, 0.025, 4.5, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("zScore");

        // NaN and non-finite absoluteRatioSlack
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, 4.0, Double.NaN, 4.5, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("absoluteRatioSlack");
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, 4.0, Double.POSITIVE_INFINITY, 4.5, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("absoluteRatioSlack");

        // NaN and non-finite maxReducedChiSquare
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, 4.0, 0.025, Double.NaN, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxReducedChiSquare");
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(
                validCounts, 4.0, 0.025, Double.POSITIVE_INFINITY, true
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxReducedChiSquare");

        // Non-finite observed counts
        EnumMap<ExecutionBranch, Number> nanCountMap = new EnumMap<>(ExecutionBranch.class);
        nanCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, Double.NaN);
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(nanCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-finite count");

        EnumMap<ExecutionBranch, Number> infCountMap = new EnumMap<>(ExecutionBranch.class);
        infCountMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, Float.POSITIVE_INFINITY);
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(infCountMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-finite count");

        Number customNanNumber = new Number() {
            @Override
            public int intValue() {
                return 1;
            }

            @Override
            public long longValue() {
                return 1L;
            }

            @Override
            public float floatValue() {
                return Float.NaN;
            }

            @Override
            public double doubleValue() {
                return Double.NaN;
            }
        };
        EnumMap<ExecutionBranch, Number> customNanMap = new EnumMap<>(ExecutionBranch.class);
        customNanMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, customNanNumber);
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(customNanMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-finite count");

        EnumMap<ExecutionBranch, Number> fractionalMap = new EnumMap<>(ExecutionBranch.class);
        fractionalMap.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 12.5);
        assertThatThrownBy(() -> BranchDistributionSpec.validateObservedCounts(fractionalMap))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Non-integral");

        // ScenarioSpec NaN guards
        assertThatThrownBy(() -> new BranchDistributionSpec.ScenarioSpec(
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                BranchCategory.CATALOG,
                260,
                Double.NaN,
                0.37,
                "GET",
                ApiHeaders.PRODUCTS_PATH,
                200,
                "summary"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("targetProbability");

        assertThatThrownBy(() -> new BranchDistributionSpec.ScenarioSpec(
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                BranchCategory.CATALOG,
                260,
                0.26,
                Double.NaN,
                "GET",
                ApiHeaders.PRODUCTS_PATH,
                200,
                "summary"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("withinCategoryShare");
    }

    @BeforeProperty
    void resetCounts() {
        propertyObservedCounts = new EnumMap<>(ExecutionBranch.class);
    }

    @Property(
            tries = 1_500,
            seed = "27012027",
            generation = GenerationMode.RANDOMIZED,
            edgeCases = EdgeCasesMode.NONE,
            shrinking = ShrinkingMode.OFF
    )
    void jqwikWeightedFrequencyStreamMatchesTargetDistribution(
            @ForAll("weightedBranch") ExecutionBranch branch
    ) {
        assertThat(branch).isNotNull();
        propertyObservedCounts.merge(branch, 1, Integer::sum);
    }

    @AfterProperty
    void verifyObservedDistribution() {
        if (propertyObservedCounts != null && !propertyObservedCounts.isEmpty()) {
            BranchDistributionSpec.ValidationResult validation = BranchDistributionSpec.validateObservedCounts(
                    propertyObservedCounts
            );
            assertThat(validation.passed())
                    .withFailMessage("Expected jqwik weighted tries to satisfy BranchDistributionSpec, violations: %s",
                            validation.violations())
                    .isTrue();
        }
    }

    @Provide
    Arbitrary<ExecutionBranch> weightedBranch() {
        List<Tuple.Tuple2<Integer, Arbitrary<ExecutionBranch>>> frequencies = BranchDistributionSpec.orderedScenarios()
                .stream()
                .map(spec -> Tuple.of(spec.frequencyWeight(), Arbitraries.just(spec.branch())))
                .toList();
        return Arbitraries.frequencyOf(frequencies);
    }
}
