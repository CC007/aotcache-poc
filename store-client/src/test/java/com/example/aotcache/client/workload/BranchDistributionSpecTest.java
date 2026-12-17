package com.example.aotcache.client.workload;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class BranchDistributionSpecTest {

    @Test
    void canonicalWeightsCoverAllTwentyBranchesWithStrictlyPositiveValuesSummingToOneAndDomainTargets() {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();

        assertThat(spec.probabilities()).hasSize(20);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            assertThat(spec.probabilityOf(branch))
                    .as("Probability of %s", branch)
                    .isGreaterThan(0.0)
                    .isLessThan(1.0);
        }

        double totalSum = spec.probabilities().values().stream()
                .mapToDouble(Double::doubleValue)
                .sum();
        assertThat(totalSum).isCloseTo(1.0, within(BranchDistributionSpec.PROBABILITY_SUM_EPSILON));

        assertThat(spec.categoryProbability(BranchCategory.CATALOG))
                .isCloseTo(0.70, within(BranchDistributionSpec.PROBABILITY_SUM_EPSILON));
        assertThat(spec.categoryProbability(BranchCategory.PRICING))
                .isCloseTo(0.15, within(BranchDistributionSpec.PROBABILITY_SUM_EPSILON));
        assertThat(spec.categoryProbability(BranchCategory.INVENTORY))
                .isCloseTo(0.08, within(BranchDistributionSpec.PROBABILITY_SUM_EPSILON));
        assertThat(spec.categoryProbability(BranchCategory.ORDERS))
                .isCloseTo(0.07, within(BranchDistributionSpec.PROBABILITY_SUM_EPSILON));
    }

    @Test
    void canonicalIntegerFrequenciesPreserveExactPermilleWeights() {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();
        Map<ExecutionBranch, Integer> frequencies = spec.canonicalIntegerFrequencies();

        assertThat(frequencies).hasSize(20);
        assertThat(frequencies.values()).allMatch(weight -> weight > 0);
        int sum = frequencies.values().stream().mapToInt(Integer::intValue).sum();
        assertThat(sum).isEqualTo(1_000);
    }

    @Test
    void rejectsIncompleteNonPositiveOrUnnormalizedDistributions() {
        EnumMap<ExecutionBranch, Double> missingBranch = new EnumMap<>(BranchDistributionSpec.canonical().probabilities());
        missingBranch.remove(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThatThrownBy(() -> BranchDistributionSpec.of(missingBranch))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing probability weight");

        EnumMap<ExecutionBranch, Double> zeroWeight = new EnumMap<>(BranchDistributionSpec.canonical().probabilities());
        zeroWeight.put(ExecutionBranch.PRODUCT_NOT_FOUND, 0.0);
        zeroWeight.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 0.37);
        assertThatThrownBy(() -> BranchDistributionSpec.of(zeroWeight))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly > 0");

        EnumMap<ExecutionBranch, Double> badSum = new EnumMap<>(BranchDistributionSpec.canonical().probabilities());
        badSum.put(ExecutionBranch.CATALOG_FAST_HOT_LIST, 0.40);
        assertThatThrownBy(() -> BranchDistributionSpec.of(badSum))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sum to 1.0");
    }

    @Test
    void seededSamplingProducesIdenticalBranchAndScenarioSequencesAcrossRuns() {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();

        List<ExecutionBranch> branchesRun1 = spec.sampleBranches(0xCAFEBABEL, 500);
        List<ExecutionBranch> branchesRun2 = spec.sampleBranches(0xCAFEBABEL, 500);
        List<ExecutionBranch> branchesDifferentSeed = spec.sampleBranches(0xDEADBEEFL, 500);

        assertThat(branchesRun1).isEqualTo(branchesRun2);
        assertThat(branchesRun1).isNotEqualTo(branchesDifferentSeed);

        List<SampledBranchScenario> scenariosRun1 = spec.sampleScenarioSequence(0x1234_5678L, 250);
        List<SampledBranchScenario> scenariosRun2 = spec.sampleScenarioSequence(0x1234_5678L, 250);

        assertThat(scenariosRun1).isEqualTo(scenariosRun2);
        for (int i = 0; i < scenariosRun1.size(); i++) {
            SampledBranchScenario step = scenariosRun1.get(i);
            assertThat(step.sequenceNumber()).isEqualTo(i);
            assertThat(step.request().expectedBranch()).isEqualTo(step.branch());
        }
    }

    @Test
    void statisticalValidatorAcceptsConformingDistributionsIncludingExactExpectedCounts() {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();

        // Exact proportional counts for n = 10,000 -> chi2 = 0.0, p = 1.0
        EnumMap<ExecutionBranch, Long> exactCounts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            exactCounts.put(branch, Math.round(spec.probabilityOf(branch) * 10_000));
        }

        DistributionValidationResult exactResult = spec.validateCounts(exactCounts);
        assertThat(exactResult.valid()).isTrue();
        assertThat(exactResult.totalObservations()).isEqualTo(10_000L);
        assertThat(exactResult.chiSquaredStatistic()).isCloseTo(0.0, within(1e-12));
        assertThat(exactResult.pValue()).isCloseTo(1.0, within(1e-12));
        assertThat(exactResult.violations()).isEmpty();
        assertThatCode(exactResult::assertValid).doesNotThrowAnyException();

        // Seeded random sample of n = 5,000
        List<ExecutionBranch> sampled = spec.sampleBranches(424242L, 5_000);
        DistributionValidationResult sampledResult = spec.validateSequence(sampled);
        assertThat(sampledResult.valid())
                .as("Violations: %s", sampledResult.violations())
                .isTrue();
        assertThat(sampledResult.pValue()).isGreaterThan(BranchDistributionSpec.DEFAULT_SIGNIFICANCE_LEVEL);
    }

    @Test
    void statisticalValidatorRejectsSkewedUniformAndEmptyDistributions() {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();

        // Uniform 5% across all 20 branches diverges sharply from Catalog 70% / Orders 7%
        EnumMap<ExecutionBranch, Long> uniformCounts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            uniformCounts.put(branch, 100L);
        }
        DistributionValidationResult uniformResult = spec.validateCounts(uniformCounts);
        assertThat(uniformResult.valid()).isFalse();
        assertThat(uniformResult.pValue()).isLessThan(1e-10);
        assertThat(uniformResult.violations()).isNotEmpty();
        assertThatThrownBy(uniformResult::assertValid)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Branch distribution validation failed");

        // Domain-skewed distribution (Catalog swapped with Orders)
        EnumMap<ExecutionBranch, Long> invertedCounts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            invertedCounts.put(branch, branch.category() == BranchCategory.ORDERS ? 300L : 10L);
        }
        DistributionValidationResult invertedResult = spec.validateCounts(invertedCounts);
        assertThat(invertedResult.valid()).isFalse();
        assertThat(invertedResult.violations())
                .anyMatch(msg -> msg.contains("Chi-squared goodness-of-fit rejected"));

        // Empty sample
        DistributionValidationResult emptyResult = spec.validateSequence(List.of());
        assertThat(emptyResult.valid()).isFalse();
        assertThat(emptyResult.totalObservations()).isZero();
    }

    @Test
    void chiSquaredUpperTailMatchesStandardCriticalValues() {
        // For df = 19:
        // chi2 = 30.1435 -> upper tail p ~ 0.05
        // chi2 = 36.1909 -> upper tail p ~ 0.01
        // chi2 = 43.8202 -> upper tail p ~ 0.001
        assertThat(BranchDistributionSpec.chiSquaredUpperTailProbability(30.1435, 19))
                .isCloseTo(0.05, within(1e-3));
        assertThat(BranchDistributionSpec.chiSquaredUpperTailProbability(36.1909, 19))
                .isCloseTo(0.01, within(5e-4));
        assertThat(BranchDistributionSpec.chiSquaredUpperTailProbability(43.8202, 19))
                .isCloseTo(0.001, within(1e-4));
    }
}
