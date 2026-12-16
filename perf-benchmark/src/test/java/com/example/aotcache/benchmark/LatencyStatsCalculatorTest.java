package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.LatencyStatsCalculator.LatencySummaryStats;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LatencyStatsCalculatorTest {

    @Test
    void computesMinMeanPercentilesAndMaxAccurately() {
        // 1 ms .. 100 ms in 1 ms steps (shuffled order via reversal/interleaving)
        long[] latenciesNanos = new long[100];
        for (int i = 0; i < 100; i++) {
            int ms = ((i * 37) % 100) + 1;
            latenciesNanos[i] = ms * 1_000_000L;
        }

        LatencySummaryStats stats = LatencyStatsCalculator.calculateFromNanos(latenciesNanos);

        assertThat(stats.sampleCount()).isEqualTo(100);
        assertThat(stats.minNanos()).isEqualTo(1_000_000L);
        assertThat(stats.meanNanos()).isCloseTo(50_500_000.0, within(0.01));
        assertThat(stats.p50Nanos()).isEqualTo(50_000_000L);
        assertThat(stats.p90Nanos()).isEqualTo(90_000_000L);
        assertThat(stats.p95Nanos()).isEqualTo(95_000_000L);
        assertThat(stats.p99Nanos()).isEqualTo(99_000_000L);
        assertThat(stats.maxNanos()).isEqualTo(100_000_000L);

        assertThat(stats.minMillis()).isCloseTo(1.0, within(1e-6));
        assertThat(stats.meanMillis()).isCloseTo(50.5, within(1e-6));
        assertThat(stats.p50Millis()).isCloseTo(50.0, within(1e-6));
        assertThat(stats.p90Millis()).isCloseTo(90.0, within(1e-6));
        assertThat(stats.p95Millis()).isCloseTo(95.0, within(1e-6));
        assertThat(stats.p99Millis()).isCloseTo(99.0, within(1e-6));
        assertThat(stats.maxMillis()).isCloseTo(100.0, within(1e-6));
    }

    @Test
    void handlesEmptyAndSingleElementSeries() {
        LatencySummaryStats empty = LatencyStatsCalculator.calculateFromNanos(new long[0]);
        assertThat(empty.sampleCount()).isZero();
        assertThat(empty.maxNanos()).isZero();

        LatencySummaryStats single = LatencyStatsCalculator.calculateFromNanos(new long[]{4_200_000L});
        assertThat(single.sampleCount()).isEqualTo(1);
        assertThat(single.minMillis()).isCloseTo(4.2, within(1e-6));
        assertThat(single.meanMillis()).isCloseTo(4.2, within(1e-6));
        assertThat(single.p50Millis()).isCloseTo(4.2, within(1e-6));
        assertThat(single.p99Millis()).isCloseTo(4.2, within(1e-6));
        assertThat(single.maxMillis()).isCloseTo(4.2, within(1e-6));
    }

    @Test
    void computesTrailingRollingMovingAverageCurve() {
        List<Long> seriesNanos = List.of(
                10_000_000L, // 10 ms -> window [10] => 10.0
                20_000_000L, // 20 ms -> window [10, 20] => 15.0
                30_000_000L, // 30 ms -> window [10, 20, 30] => 20.0
                40_000_000L, // 40 ms -> window [20, 30, 40] => 30.0
                10_000_000L  // 10 ms -> window [30, 40, 10] => 26.666667
        );

        List<Double> movingAvg = LatencyStatsCalculator.computeMovingAverageMillis(seriesNanos, 3);
        assertThat(movingAvg).hasSize(5);
        assertThat(movingAvg.get(0)).isCloseTo(10.0, within(1e-6));
        assertThat(movingAvg.get(1)).isCloseTo(15.0, within(1e-6));
        assertThat(movingAvg.get(2)).isCloseTo(20.0, within(1e-6));
        assertThat(movingAvg.get(3)).isCloseTo(30.0, within(1e-6));
        assertThat(movingAvg.get(4)).isCloseTo(80.0 / 3.0, within(1e-6));
    }

    @Test
    void rejectsNegativeLatencyOrInvalidWindow() {
        assertThatThrownBy(() -> LatencyStatsCalculator.calculateFromNanos(new long[]{100L, -1L}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LatencyStatsCalculator.computeMovingAverageMillis(List.of(100L), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
