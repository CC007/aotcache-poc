package com.example.aotcache.benchmark;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Computes nanosecond/millisecond latency percentiles, summary aggregates, and rolling moving-average curves.
 */
public final class LatencyStatsCalculator {

    private static final double NANOS_PER_MILLI = 1_000_000.0;

    private LatencyStatsCalculator() {
    }

    /**
     * Summary latency distribution metrics across a post-startup call sequence.
     */
    public record LatencySummaryStats(
            @JsonProperty("sampleCount") int sampleCount,
            @JsonProperty("minNanos") long minNanos,
            @JsonProperty("meanNanos") double meanNanos,
            @JsonProperty("p50Nanos") long p50Nanos,
            @JsonProperty("p90Nanos") long p90Nanos,
            @JsonProperty("p95Nanos") long p95Nanos,
            @JsonProperty("p99Nanos") long p99Nanos,
            @JsonProperty("maxNanos") long maxNanos,
            @JsonProperty("minMillis") double minMillis,
            @JsonProperty("meanMillis") double meanMillis,
            @JsonProperty("p50Millis") double p50Millis,
            @JsonProperty("p90Millis") double p90Millis,
            @JsonProperty("p95Millis") double p95Millis,
            @JsonProperty("p99Millis") double p99Millis,
            @JsonProperty("maxMillis") double maxMillis
    ) {
        public static LatencySummaryStats empty() {
            return new LatencySummaryStats(0, 0L, 0.0, 0L, 0L, 0L, 0L, 0L, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        }
    }

    public static double nanosToMillis(long nanos) {
        return nanos / NANOS_PER_MILLI;
    }

    public static LatencySummaryStats calculateFromSamples(List<RequestSample> samples) {
        Objects.requireNonNull(samples, "samples");
        if (samples.isEmpty()) {
            return LatencySummaryStats.empty();
        }
        long[] latencies = new long[samples.size()];
        for (int i = 0; i < samples.size(); i++) {
            RequestSample sample = Objects.requireNonNull(samples.get(i), "samples must not contain null elements");
            latencies[i] = sample.latencyNanos();
        }
        return calculateFromNanos(latencies);
    }

    public static LatencySummaryStats calculateFromNanos(long[] rawLatenciesNanos) {
        Objects.requireNonNull(rawLatenciesNanos, "rawLatenciesNanos");
        if (rawLatenciesNanos.length == 0) {
            return LatencySummaryStats.empty();
        }

        long[] sorted = Arrays.copyOf(rawLatenciesNanos, rawLatenciesNanos.length);
        double totalNanos = 0.0;
        for (long value : sorted) {
            if (value < 0L) {
                throw new IllegalArgumentException("Latency values must be >= 0, got: " + value);
            }
            totalNanos += value;
        }
        Arrays.sort(sorted);

        long minNanos = sorted[0];
        long maxNanos = sorted[sorted.length - 1];
        double meanNanos = totalNanos / sorted.length;
        long p50Nanos = nearestRankPercentile(sorted, 0.50);
        long p90Nanos = nearestRankPercentile(sorted, 0.90);
        long p95Nanos = nearestRankPercentile(sorted, 0.95);
        long p99Nanos = nearestRankPercentile(sorted, 0.99);

        return new LatencySummaryStats(
                sorted.length,
                minNanos,
                meanNanos,
                p50Nanos,
                p90Nanos,
                p95Nanos,
                p99Nanos,
                maxNanos,
                nanosToMillis(minNanos),
                meanNanos / NANOS_PER_MILLI,
                nanosToMillis(p50Nanos),
                nanosToMillis(p90Nanos),
                nanosToMillis(p95Nanos),
                nanosToMillis(p99Nanos),
                nanosToMillis(maxNanos)
        );
    }

    /**
     * Computes nearest-rank percentile on a pre-sorted non-empty array for {@code quantile} in {@code (0.0, 1.0]}.
     */
    public static long nearestRankPercentile(long[] sortedLatenciesNanos, double quantile) {
        Objects.requireNonNull(sortedLatenciesNanos, "sortedLatenciesNanos");
        if (sortedLatenciesNanos.length == 0) {
            throw new IllegalArgumentException("sortedLatenciesNanos must not be empty");
        }
        if (!Double.isFinite(quantile) || quantile <= 0.0 || quantile > 1.0) {
            throw new IllegalArgumentException("quantile must be in (0.0, 1.0], got: " + quantile);
        }
        int rank = (int) Math.ceil(quantile * sortedLatenciesNanos.length);
        int index = Math.clamp(rank - 1, 0, sortedLatenciesNanos.length - 1);
        return sortedLatenciesNanos[index];
    }

    /**
     * Computes the trailing rolling moving-average curve (in milliseconds) with window size {@code windowSize}.
     * Early points ({@code i < windowSize - 1}) average over the prefix {@code [0..i]}.
     */
    public static List<Double> computeMovingAverageMillis(List<Long> latenciesNanos, int windowSize) {
        Objects.requireNonNull(latenciesNanos, "latenciesNanos");
        if (windowSize <= 0) {
            throw new IllegalArgumentException("windowSize must be > 0, got: " + windowSize);
        }
        if (latenciesNanos.isEmpty()) {
            return List.of();
        }
        long[] primitive = new long[latenciesNanos.size()];
        for (int i = 0; i < latenciesNanos.size(); i++) {
            Long value = Objects.requireNonNull(latenciesNanos.get(i), "latenciesNanos must not contain null");
            primitive[i] = value;
        }
        return computeMovingAverageMillis(primitive, windowSize);
    }

    public static List<Double> computeMovingAverageMillis(long[] latenciesNanos, int windowSize) {
        Objects.requireNonNull(latenciesNanos, "latenciesNanos");
        if (windowSize <= 0) {
            throw new IllegalArgumentException("windowSize must be > 0, got: " + windowSize);
        }
        if (latenciesNanos.length == 0) {
            return List.of();
        }

        List<Double> movingAverages = new ArrayList<>(latenciesNanos.length);
        double windowSumNanos = 0.0;
        for (int i = 0; i < latenciesNanos.length; i++) {
            long value = latenciesNanos[i];
            if (value < 0L) {
                throw new IllegalArgumentException("Latency values must be >= 0, got: " + value);
            }
            windowSumNanos += value;
            if (i >= windowSize) {
                windowSumNanos -= latenciesNanos[i - windowSize];
            }
            int activeWindowCount = Math.min(i + 1, windowSize);
            double avgMillis = (windowSumNanos / activeWindowCount) / NANOS_PER_MILLI;
            movingAverages.add(avgMillis);
        }
        return Collections.unmodifiableList(movingAverages);
    }

    public static List<RequestSample> attachMovingAverages(List<RequestSample> samples, int windowSize) {
        Objects.requireNonNull(samples, "samples");
        if (windowSize <= 0) {
            throw new IllegalArgumentException("windowSize must be > 0, got: " + windowSize);
        }
        if (samples.isEmpty()) {
            return List.of();
        }
        long[] latencies = new long[samples.size()];
        for (int i = 0; i < samples.size(); i++) {
            latencies[i] = Objects.requireNonNull(samples.get(i), "sample").latencyNanos();
        }
        List<Double> movingAverages = computeMovingAverageMillis(latencies, windowSize);
        List<RequestSample> enriched = new ArrayList<>(samples.size());
        for (int i = 0; i < samples.size(); i++) {
            enriched.add(samples.get(i).withMovingAverageMillis(movingAverages.get(i)));
        }
        return Collections.unmodifiableList(enriched);
    }
}
