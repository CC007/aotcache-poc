package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.BenchmarkSuiteResult.ComparisonSummary;
import com.example.aotcache.benchmark.LatencyStatsCalculator.LatencySummaryStats;
import com.example.aotcache.benchmark.TargetProcessLauncher.PreparedTarget;
import com.example.aotcache.benchmark.TargetProcessLauncher.TargetProcessHandle;
import com.example.aotcache.client.ApiCallResult;
import com.example.aotcache.client.StoreApiClient;
import com.example.aotcache.client.scenario.BranchDistributionSpec;
import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

/**
 * Cold-start benchmark runner measuring exact nanosecond Time-Until-First-Response (TTFR) on
 * {@code GET /api/health} via {@link StoreApiClient} followed immediately by a deterministic
 * weighted API call sequence sampled from {@link BranchDistributionSpec}.
 */
public final class ColdStartBenchmarkRunner {

    private static final Duration HEALTH_PROBE_TIMEOUT = Duration.ofMillis(250);

    private final TargetProcessLauncher processLauncher;
    private final ObjectMapper objectMapper;

    public ColdStartBenchmarkRunner() {
        this(new StoreJarProcessLauncher(), ContractJson.mapper());
    }

    public ColdStartBenchmarkRunner(TargetProcessLauncher processLauncher) {
        this(processLauncher, ContractJson.mapper());
    }

    public ColdStartBenchmarkRunner(TargetProcessLauncher processLauncher, ObjectMapper objectMapper) {
        this.processLauncher = Objects.requireNonNull(processLauncher, "processLauncher");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    /**
     * Executes the benchmark suite according to {@link BenchmarkConfig#aotMode()}:
     * {@code FALSE} (baseline only), {@code TRUE} (AOTCache only), or {@code COMPARE} (cold baseline
     * followed by cold AOTCache using the exact same deterministic {@link BranchScenarioTemplate} sequence).
     */
    public BenchmarkSuiteResult runSuite(BenchmarkConfig config) throws IOException, InterruptedException {
        Objects.requireNonNull(config, "config");

        List<BranchScenarioTemplate> scenarioSequence =
                BranchDistributionSpec.sampleScenarioSequence(config.requestCount(), config.seed());

        List<BenchmarkRunResult> runs = new ArrayList<>(2);
        BenchmarkRunResult baselineRun = null;
        BenchmarkRunResult aotRun = null;

        try (HttpClient httpClient = createPreWarmedHttpClient(scenarioSequence)) {
            if (config.aotMode().runsBaseline()) {
                baselineRun = executeSingleColdRun(config, false, scenarioSequence, httpClient);
                runs.add(baselineRun);
            }
            if (config.aotMode().runsAotCache()) {
                aotRun = executeSingleColdRun(config, true, scenarioSequence, httpClient);
                runs.add(aotRun);
            }
        }

        ComparisonSummary comparison = (baselineRun != null && aotRun != null)
                ? ComparisonSummary.between(baselineRun, aotRun)
                : null;

        return new BenchmarkSuiteResult(
                config.aotMode(),
                Instant.now(),
                config.requestCount(),
                config.seed(),
                config.movingAverageWindow(),
                runs,
                comparison
        );
    }

    /**
     * Executes a single cold-start run for the requested AOT mode flag ({@code aotCacheEnabled}).
     */
    public BenchmarkRunResult runSingle(BenchmarkConfig config, boolean aotCacheEnabled)
            throws IOException, InterruptedException {
        Objects.requireNonNull(config, "config");
        List<BranchScenarioTemplate> scenarioSequence =
                BranchDistributionSpec.sampleScenarioSequence(config.requestCount(), config.seed());
        try (HttpClient httpClient = createPreWarmedHttpClient(scenarioSequence)) {
            return executeSingleColdRun(config, aotCacheEnabled, scenarioSequence, httpClient);
        }
    }

    private BenchmarkRunResult executeSingleColdRun(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            List<BranchScenarioTemplate> scenarioSequence,
            HttpClient httpClient
    ) throws IOException, InterruptedException {
        PreparedTarget preparedTarget = processLauncher.prepare(config, aotCacheEnabled);
        URI baseUri = preparedTarget.baseUri();

        Duration probeTimeout = minDuration(HEALTH_PROBE_TIMEOUT, config.startupTimeout());
        try (
                StoreApiClient probeClient = StoreApiClient.builder(baseUri)
                        .httpClient(httpClient)
                        .objectMapper(objectMapper)
                        .requestTimeout(probeTimeout)
                        .closeHttpClientOnClose(false)
                        .build();
                StoreApiClient workloadClient = StoreApiClient.builder(baseUri)
                        .httpClient(httpClient)
                        .objectMapper(objectMapper)
                        .requestTimeout(config.requestTimeout())
                        .closeHttpClientOnClose(false)
                        .build()
        ) {
            Instant startedAt = Instant.now();
            TargetProcessHandle handle = null;
            try {
                long t0 = System.nanoTime();
                handle = preparedTarget.start();

                ReadinessProbeOutcome readiness = awaitFirstHealthResponse(
                        probeClient,
                        handle,
                        t0,
                        config.pollInterval(),
                        config.startupTimeout()
                );

                long ttfrNanos = Math.max(0L, readiness.firstResponseNanoTime() - t0);
                double ttfrMillis = LatencyStatsCalculator.nanosToMillis(ttfrNanos);

                List<RequestSample> rawSamples = new ArrayList<>(scenarioSequence.size());
                EnumMap<ExecutionBranch, Long> branchCounts = new EnumMap<>(ExecutionBranch.class);
                for (ExecutionBranch branch : ExecutionBranch.values()) {
                    branchCounts.put(branch, 0L);
                }

                for (int i = 0; i < scenarioSequence.size(); i++) {
                    BranchScenarioTemplate template = scenarioSequence.get(i);
                    ApiCallResult<?> response = executeScenarioCall(workloadClient, template);
                    long callEnd = System.nanoTime();

                    long latencyNanos = Math.max(0L, response.durationNanos());
                    double latencyMillis = LatencyStatsCalculator.nanosToMillis(latencyNanos);
                    double elapsedSinceStartMillis = LatencyStatsCalculator.nanosToMillis(Math.max(0L, callEnd - t0));

                    ExecutionBranch observedBranch = response.executionBranch().orElse(null);
                    ExecutionBranch effectiveBranch = observedBranch != null ? observedBranch : template.branch();
                    branchCounts.merge(effectiveBranch, 1L, Long::sum);

                    rawSamples.add(new RequestSample(
                            i,
                            template.branch(),
                            observedBranch,
                            template.category(),
                            template.httpMethod(),
                            template.requestPath(),
                            response.statusCode(),
                            template.expectedHttpStatus(),
                            latencyNanos,
                            latencyMillis,
                            0.0,
                            elapsedSinceStartMillis
                    ));
                }

                List<RequestSample> samplesWithMovingAvg = LatencyStatsCalculator.attachMovingAverages(
                        rawSamples,
                        config.movingAverageWindow()
                );
                List<Double> movingAvgSeries = samplesWithMovingAvg.stream()
                        .map(RequestSample::movingAverageMillis)
                        .toList();
                LatencySummaryStats latencyStats = LatencyStatsCalculator.calculateFromSamples(samplesWithMovingAvg);

                requestGracefulShutdownQuietly(probeClient);

                return new BenchmarkRunResult(
                        BenchmarkRunResult.defaultLabel(aotCacheEnabled),
                        aotCacheEnabled,
                        startedAt,
                        ttfrNanos,
                        ttfrMillis,
                        readiness.attempts(),
                        config.movingAverageWindow(),
                        readiness.healthMetadata(),
                        latencyStats,
                        movingAvgSeries,
                        branchCounts,
                        samplesWithMovingAvg
                );
            } finally {
                if (handle != null) {
                    requestGracefulShutdownQuietly(probeClient);
                    handle.close();
                }
            }
        }
    }

    private static ApiCallResult<?> executeScenarioCall(
            StoreApiClient workloadClient,
            BranchScenarioTemplate template
    ) throws IOException, InterruptedException {
        try {
            return workloadClient.executeScenario(template);
        } catch (UncheckedIOException uio) {
            throw uio.getCause();
        } catch (IllegalStateException ex) {
            if (ex.getCause() instanceof InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            }
            throw ex;
        }
    }

    private static ReadinessProbeOutcome awaitFirstHealthResponse(
            StoreApiClient probeClient,
            TargetProcessHandle handle,
            long t0,
            Duration pollInterval,
            Duration startupTimeout
    ) throws InterruptedException {
        long deadlineNanos = t0 + startupTimeout.toNanos();
        long pollParkNanos = pollInterval.toNanos();
        int attempts = 0;
        Throwable lastError = null;
        int lastStatus = -1;

        while (System.nanoTime() <= deadlineNanos) {
            attempts++;
            try {
                ApiCallResult<HealthMetadataResponse> response = probeClient.checkHealth();
                lastStatus = response.statusCode();
                if (lastStatus == 200) {
                    long t1 = System.nanoTime();
                    return new ReadinessProbeOutcome(t1, attempts, response.body().orElse(null));
                }
            } catch (UncheckedIOException uio) {
                lastError = uio.getCause() != null ? uio.getCause() : uio;
            } catch (IllegalStateException ex) {
                if (ex.getCause() instanceof InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ie;
                }
                lastError = ex;
            }

            if (!handle.isAlive()) {
                String diag = handle.diagnostics();
                throw new IllegalStateException(buildPrematureExitMessage(attempts, lastStatus, diag), lastError);
            }

            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                break;
            }
            LockSupport.parkNanos(Math.min(pollParkNanos, remainingNanos));
            if (Thread.interrupted()) {
                throw new InterruptedException("Interrupted while polling /api/health for cold-start TTFR");
            }
        }

        String diag = handle.diagnostics();
        String suffix = (diag == null || diag.isBlank()) ? "" : "\nProcess output:\n" + diag;
        URI healthUri = probeClient.baseUri().resolve(ApiPaths.HEALTH);
        throw new IllegalStateException(
                "Timed out after " + startupTimeout.toMillis() + " ms (" + attempts
                        + " polls, lastStatus=" + lastStatus + ") waiting for 200 OK from " + healthUri
                        + suffix,
                lastError
        );
    }

    private static String buildPrematureExitMessage(int attempts, int lastStatus, String diagnostics) {
        String base = "Target process exited prematurely before /api/health returned 200 OK (polls="
                + attempts + ", lastStatus=" + lastStatus + ")";
        if (diagnostics == null || diagnostics.isBlank()) {
            return base;
        }
        return base + "\nProcess output:\n" + diagnostics;
    }

    private static void requestGracefulShutdownQuietly(StoreApiClient client) {
        try {
            client.shutdown();
        } catch (IllegalStateException ex) {
            if (ex.getCause() instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } catch (Exception ignored) {
            // Best-effort graceful shutdown; TargetProcessHandle.close() guarantees process cleanup.
        }
    }

    private HttpClient createPreWarmedHttpClient(List<BranchScenarioTemplate> scenarioSequence) throws IOException {
        // Warm up Jackson serializers/deserializers for scenario request bodies and HealthMetadataResponse before t0.
        for (BranchScenarioTemplate template : scenarioSequence) {
            if (template.hasRequestBody()) {
                objectMapper.writeValueAsString(template.requestBody());
            }
        }
        byte[] warmupHealthBytes = objectMapper.writeValueAsBytes(
                new HealthMetadataResponse("UP", 1L, 1L, 1L, "27", false, List.of())
        );
        objectMapper.readValue(warmupHealthBytes, HealthMetadataResponse.class);

        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(HEALTH_PROBE_TIMEOUT)
                .build();
        // Warm up HttpClient internal selector/request machinery against an unbound local URI so classloading
        // and selector thread initialization finish prior to t0 = System.nanoTime().
        try {
            int closedPort = StoreJarProcessLauncher.allocateEphemeralPort();
            HttpRequest warmupProbe = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + closedPort + "/warmup"))
                    .GET()
                    .timeout(Duration.ofMillis(50))
                    .build();
            client.send(warmupProbe, HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Expected connection refused; HttpClient internal state is now initialized.
        }
        return client;
    }

    private static Duration minDuration(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private record ReadinessProbeOutcome(
            long firstResponseNanoTime,
            int attempts,
            HealthMetadataResponse healthMetadata
    ) {
    }
}
