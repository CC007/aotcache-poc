package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ExecutionBranch;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Computes cold-start TTFR, post-startup latency percentiles (min, mean, p50, p90, p95, p99, max),
 * throughput, and per-branch execution counts.
 */
public final class LatencyStatsCalculator {

    private LatencyStatsCalculator() {
    }

    /**
     * Computes aggregated {@link LatencyStats} from TTFR nanoseconds, total workload wall-clock nanoseconds,
     * and the sequence of post-startup {@link RequestSample} records.
     */
    public static LatencyStats calculate(long ttfrNanos, long workloadElapsedNanos, List<RequestSample> samples) {
        if (ttfrNanos < 0L) {
            throw new IllegalArgumentException("ttfrNanos must be >= 0, got: " + ttfrNanos);
        }
        if (workloadElapsedNanos < 0L) {
            throw new IllegalArgumentException("workloadElapsedNanos must be >= 0, got: " + workloadElapsedNanos);
        }
        Objects.requireNonNull(samples, "samples must not be null");

        double ttfrMillis = ttfrNanos / 1_000_000.0;
        double ttfrMicros = ttfrNanos / 1_000.0;

        EnumMap<ExecutionBranch, Long> branchCounts = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            branchCounts.put(branch, 0L);
        }
        Map<Integer, Long> statusCounts = new TreeMap<>();

        if (samples.isEmpty()) {
            return new LatencyStats(
                    ttfrMillis,
                    ttfrMicros,
                    0,
                    workloadElapsedNanos / 1_000_000.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    branchCounts,
                    statusCounts
            );
        }

        int n = samples.size();
        double[] latenciesMs = new double[n];
        double sumMs = 0.0;
        long sumSampleNanos = 0L;

        for (int i = 0; i < n; i++) {
            RequestSample sample = Objects.requireNonNull(samples.get(i), "samples[" + i + "] must not be null");
            double ms = sample.latencyMillis();
            latenciesMs[i] = ms;
            sumMs += ms;
            sumSampleNanos += sample.latencyNanos();
            branchCounts.merge(sample.observedBranch(), 1L, Long::sum);
            statusCounts.merge(sample.httpStatus(), 1L, Long::sum);
        }

        Arrays.sort(latenciesMs);

        long effectiveElapsedNanos = workloadElapsedNanos > 0L ? workloadElapsedNanos : sumSampleNanos;
        double workloadMillis = effectiveElapsedNanos / 1_000_000.0;
        double throughputReqPerSec = effectiveElapsedNanos > 0L
                ? (n * 1_000_000_000.0) / effectiveElapsedNanos
                : 0.0;

        double minMs = latenciesMs[0];
        double maxMs = latenciesMs[n - 1];
        double meanMs = sumMs / n;
        double p50Ms = percentileSorted(latenciesMs, 50.0);
        double p90Ms = percentileSorted(latenciesMs, 90.0);
        double p95Ms = percentileSorted(latenciesMs, 95.0);
        double p99Ms = percentileSorted(latenciesMs, 99.0);

        return new LatencyStats(
                ttfrMillis,
                ttfrMicros,
                n,
                workloadMillis,
                throughputReqPerSec,
                minMs,
                meanMs,
                p50Ms,
                p90Ms,
                p95Ms,
                p99Ms,
                maxMs,
                branchCounts,
                statusCounts
        );
    }

    /**
     * Computes a continuous interpolated percentile ({@code 0.0 <= p <= 100.0}) over a non-empty sorted array.
     */
    public static double percentileSorted(double[] sortedValues, double percentile) {
        Objects.requireNonNull(sortedValues, "sortedValues must not be null");
        if (sortedValues.length == 0) {
            throw new IllegalArgumentException("sortedValues must not be empty");
        }
        if (!Double.isFinite(percentile) || percentile < 0.0 || percentile > 100.0) {
            throw new IllegalArgumentException("percentile must be in [0, 100], got: " + percentile);
        }
        if (sortedValues.length == 1) {
            return sortedValues[0];
        }
        double position = (percentile / 100.0) * (sortedValues.length - 1);
        int lowerIndex = (int) Math.floor(position);
        int upperIndex = (int) Math.ceil(position);
        if (lowerIndex == upperIndex) {
            return sortedValues[lowerIndex];
        }
        double fraction = position - lowerIndex;
        return sortedValues[lowerIndex] + fraction * (sortedValues[upperIndex] - sortedValues[lowerIndex]);
    }

    /**
     * Computes causal trailing moving-average series over request latencies with window size {@code window}.
     */
    public static double[] trailingMovingAverage(List<RequestSample> samples, int window) {
        Objects.requireNonNull(samples, "samples must not be null");
        if (window <= 0) {
            throw new IllegalArgumentException("window must be >= 1, got: " + window);
        }
        int n = samples.size();
        double[] smoothed = new double[n];
        double runningSum = 0.0;
        for (int i = 0; i < n; i++) {
            runningSum += samples.get(i).latencyMillis();
            if (i >= window) {
                runningSum -= samples.get(i - window).latencyMillis();
                smoothed[i] = runningSum / window;
            } else {
                smoothed[i] = runningSum / (i + 1);
            }
        }
        return smoothed;
    }
}
