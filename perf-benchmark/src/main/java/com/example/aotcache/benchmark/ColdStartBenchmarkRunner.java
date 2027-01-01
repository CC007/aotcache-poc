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
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

import static java.util.Objects.requireNonNull;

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
        this.processLauncher = requireNonNull(processLauncher, "processLauncher");
        this.objectMapper = requireNonNull(objectMapper, "objectMapper");
    }

    /**
     * Executes the benchmark suite according to {@link BenchmarkConfig#aotMode()}:
     * {@code FALSE} (baseline only), {@code TRUE} (AOTCache only), or {@code COMPARE} (cold baseline
     * followed by cold AOTCache using the exact same deterministic {@link BranchScenarioTemplate} sequence).
     */
    public BenchmarkSuiteResult runSuite(BenchmarkConfig config) throws IOException, InterruptedException {
        requireNonNull(config, "config");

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
        requireNonNull(config, "config");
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
        try (var preparedTarget = processLauncher.prepare(config, aotCacheEnabled)) {
            return executePreparedRun(config, aotCacheEnabled, scenarioSequence, httpClient, preparedTarget);
        }
    }

    private BenchmarkRunResult executePreparedRun(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            List<BranchScenarioTemplate> scenarioSequence,
            HttpClient httpClient,
            PreparedTarget preparedTarget
    ) throws IOException, InterruptedException {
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

                    validateScenarioResponse(i, template, response);

                    long latencyNanos = Math.max(0L, response.durationNanos());
                    double latencyMillis = LatencyStatsCalculator.nanosToMillis(latencyNanos);
                    double elapsedSinceStartMillis = LatencyStatsCalculator.nanosToMillis(Math.max(0L, callEnd - t0));

                    ExecutionBranch observedBranch = response.executionBranch().orElseThrow();
                    branchCounts.merge(observedBranch, 1L, Long::sum);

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

    private static void validateScenarioResponse(
            int sequenceIndex,
            BranchScenarioTemplate template,
            ApiCallResult<?> response
    ) {
        int expectedStatus = template.expectedHttpStatus();
        int actualStatus = response.statusCode();
        if (actualStatus != expectedStatus) {
            throw new IllegalStateException(
                    "Unexpected HTTP status for scenario #" + sequenceIndex
                            + " (" + template.httpMethod() + " " + template.requestPath()
                            + ", expectedBranch=" + template.branch() + "): expected "
                            + expectedStatus + " but got " + actualStatus
            );
        }

        ExecutionBranch expectedBranch = template.branch();
        ExecutionBranch observedBranch = response.executionBranch().orElseThrow(() ->
                new IllegalStateException(
                        "Missing X-Execution-Branch header for scenario #" + sequenceIndex
                                + " (" + template.httpMethod() + " " + template.requestPath()
                                + ", status=" + actualStatus
                                + ", expectedBranch=" + expectedBranch + ")"
                ));

        if (observedBranch != expectedBranch) {
            throw new IllegalStateException(
                    "Mismatched X-Execution-Branch for scenario #" + sequenceIndex
                            + " (" + template.httpMethod() + " " + template.requestPath()
                            + ", status=" + actualStatus + "): expected "
                            + expectedBranch + " but observed " + observedBranch
            );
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
                    if (t1 <= deadlineNanos) {
                        return new ReadinessProbeOutcome(t1, attempts, response.body().orElse(null));
                    }
                    break;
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
                new HealthMetadataResponse(
                        "UP",
                        1L,
                        1L,
                        1L,
                        "27",
                        "jdbc:h2:file:./build/data/store-db/retail",
                        "org.h2.Driver",
                        false,
                        List.of())
        );
        objectMapper.readValue(warmupHealthBytes, HealthMetadataResponse.class);

        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(HEALTH_PROBE_TIMEOUT)
                .build();
        // Complete a full local HTTP exchange through StoreApiClient.checkHealth() so HttpClient response
        // handling and StoreApiClient/ClientHttpCodec result processing are warm prior to either run's t0.
        HttpServer warmupServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            warmupServer.createContext(ApiPaths.HEALTH, exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, warmupHealthBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(warmupHealthBytes);
                }
            });
            warmupServer.start();
            URI warmupBaseUri = URI.create("http://127.0.0.1:" + warmupServer.getAddress().getPort());
            try (StoreApiClient warmupClient = StoreApiClient.builder(warmupBaseUri)
                    .httpClient(client)
                    .objectMapper(objectMapper)
                    .requestTimeout(HEALTH_PROBE_TIMEOUT)
                    .closeHttpClientOnClose(false)
                    .build()) {
                ApiCallResult<HealthMetadataResponse> warmupResult = warmupClient.checkHealth();
                if (warmupResult.statusCode() != 200 || warmupResult.body().isEmpty()) {
                    throw new IllegalStateException(
                            "Pre-warm checkHealth() failed with status=" + warmupResult.statusCode());
                }
            }
        } catch (RuntimeException ex) {
            client.close();
            if (ex.getCause() instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw ex;
        } finally {
            warmupServer.stop(0);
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
