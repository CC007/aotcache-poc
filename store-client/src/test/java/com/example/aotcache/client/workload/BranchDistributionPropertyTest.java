package com.example.aotcache.client.workload;

import com.example.aotcache.contract.ExecutionBranch;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.EdgeCasesMode;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.ShrinkingMode;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.lifecycle.AfterProperty;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BranchDistributionPropertyTest {

    private final Map<ExecutionBranch, Long> accumulatedSingleDraws = new EnumMap<>(ExecutionBranch.class);

    @Property(tries = 30)
    void seededSamplingIsDeterministicAndConformsToExpectedDistribution(
            @ForAll long seed,
            @ForAll @IntRange(min = 2_000, max = 4_000) int sampleSize
    ) {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();

        List<SampledBranchScenario> firstRun = spec.sampleScenarioSequence(seed, sampleSize);
        List<SampledBranchScenario> secondRun = spec.sampleScenarioSequence(seed, sampleSize);

        assertThat(firstRun).isEqualTo(secondRun);

        List<ExecutionBranch> branches = firstRun.stream()
                .map(SampledBranchScenario::branch)
                .toList();

        // Use a low false-positive threshold across 30 random property tries
        DistributionValidationResult result = spec.validateCounts(
                BranchDistributionSpec.countBranches(branches),
                4.5,
                0.015,
                1e-5
        );
        result.assertValid();
    }

    @Property(tries = 2_500, edgeCases = EdgeCasesMode.NONE, shrinking = ShrinkingMode.OFF)
    void jqwikFrequencyOfSingleDrawsConformAcrossTries(
            @ForAll("weightedBranch") ExecutionBranch sampledBranch
    ) {
        assertThat(BranchScenarioTemplate.forBranch(sampledBranch).branch()).isEqualTo(sampledBranch);
        accumulatedSingleDraws.merge(sampledBranch, 1L, Long::sum);
    }

    @AfterProperty
    void verifyAccumulatedSingleDrawsIfPopulated() {
        if (!accumulatedSingleDraws.isEmpty()) {
            try {
                DistributionValidationResult result = BranchDistributionSpec.canonical().validateCounts(
                        accumulatedSingleDraws,
                        4.5,
                        0.015,
                        1e-5
                );
                result.assertValid();
            } finally {
                accumulatedSingleDraws.clear();
            }
        }
    }

    @Property(tries = 10, edgeCases = EdgeCasesMode.NONE, shrinking = ShrinkingMode.OFF)
    void jqwikFrequencyArbitraryBackedByCanonicalWeightsConformsToSpec(
            @ForAll("weightedBranchBatches") List<ExecutionBranch> batch
    ) {
        BranchDistributionSpec spec = BranchDistributionSpec.canonical();
        DistributionValidationResult result = spec.validateCounts(
                BranchDistributionSpec.countBranches(batch),
                4.5,
                0.015,
                1e-5
        );
        result.assertValid();
    }

    @Provide
    Arbitrary<ExecutionBranch> weightedBranch() {
        Map<ExecutionBranch, Integer> frequencies = BranchDistributionSpec.canonical().canonicalIntegerFrequencies();
        List<Tuple.Tuple2<Integer, Arbitrary<ExecutionBranch>>> pairs = frequencies.entrySet().stream()
                .map(entry -> Tuple.of(entry.getValue(), Arbitraries.just(entry.getKey())))
                .toList();
        return Arbitraries.frequencyOf(pairs).withoutEdgeCases();
    }

    @Provide
    Arbitrary<List<ExecutionBranch>> weightedBranchBatches() {
        Map<ExecutionBranch, Integer> frequencies = BranchDistributionSpec.canonical().canonicalIntegerFrequencies();
        List<Tuple.Tuple2<Integer, ExecutionBranch>> weightedValues = new ArrayList<>(frequencies.size());
        for (Map.Entry<ExecutionBranch, Integer> entry : frequencies.entrySet()) {
            weightedValues.add(Tuple.of(entry.getValue(), entry.getKey()));
        }
        return Arbitraries.frequency(weightedValues)
                .withoutEdgeCases()
                .list()
                .ofSize(2_500)
                .withoutEdgeCases();
    }
}
