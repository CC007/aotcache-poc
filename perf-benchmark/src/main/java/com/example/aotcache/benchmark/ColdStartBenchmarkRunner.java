package com.example.aotcache.benchmark;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.benchmark.BenchmarkSuiteResult.ComparisonSummary;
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
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.jspecify.annotations.Nullable;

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

        var scenarioSequence =
                BranchDistributionSpec.sampleScenarioSequence(config.requestCount(), config.seed());

        var runs = new ArrayList<BenchmarkRunResult>(2);
        BenchmarkRunResult baselineRun;
        BenchmarkRunResult aotRun;

        try (var httpClient = createPreWarmedHttpClient(scenarioSequence)) {
            if (config.aotMode().runsBaseline()) {
                baselineRun = executeSingleColdRun(config, false, scenarioSequence, httpClient);
                runs.add(baselineRun);
            } else {
                baselineRun = null;
            }
            if (config.aotMode().runsAotCache()) {
                aotRun = executeSingleColdRun(config, true, scenarioSequence, httpClient);
                runs.add(aotRun);
            } else {
                aotRun = null;
            }
        }

        var comparison = (baselineRun != null && aotRun != null)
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
        var scenarioSequence =
                BranchDistributionSpec.sampleScenarioSequence(config.requestCount(), config.seed());
        try (var httpClient = createPreWarmedHttpClient(scenarioSequence)) {
            return executeSingleColdRun(config, aotCacheEnabled, scenarioSequence, httpClient);
        }
    }

    private BenchmarkRunResult executeSingleColdRun(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            List<BranchScenarioTemplate> scenarioSequence,
            HttpClient httpClient
    ) throws IOException, InterruptedException {
        var preparedTarget = processLauncher.prepare(config, aotCacheEnabled);
        var baseUri = preparedTarget.baseUri();

        var probeTimeout = minDuration(HEALTH_PROBE_TIMEOUT, config.startupTimeout());
        try (
                var probeClient = StoreApiClient.builder(baseUri)
                        .httpClient(httpClient)
                        .objectMapper(objectMapper)
                        .requestTimeout(probeTimeout)
                        .closeHttpClientOnClose(false)
                        .build();
                var workloadClient = StoreApiClient.builder(baseUri)
                        .httpClient(httpClient)
                        .objectMapper(objectMapper)
                        .requestTimeout(config.requestTimeout())
                        .closeHttpClientOnClose(false)
                        .build()
        ) {
            var startedAt = Instant.now();
            var t0 = System.nanoTime();
            try (var handle = preparedTarget.start()) {
                try {
                    var readiness = awaitFirstHealthResponse(
                            probeClient,
                            handle,
                            t0,
                            config.pollInterval(),
                            config.startupTimeout()
                    );

                    var ttfrNanos = Math.max(0L, readiness.firstResponseNanoTime() - t0);
                    var ttfrMillis = LatencyStatsCalculator.nanosToMillis(ttfrNanos);

                    var rawSamples = new ArrayList<RequestSample>(scenarioSequence.size());
                    var branchCounts = new EnumMap<ExecutionBranch, Long>(ExecutionBranch.class);
                    for (var branch : ExecutionBranch.values()) {
                        branchCounts.put(branch, 0L);
                    }

                    for (var i = 0; i < scenarioSequence.size(); i++) {
                        var template = scenarioSequence.get(i);
                        var response = executeScenarioCall(workloadClient, template);
                        var callEnd = System.nanoTime();

                        validateScenarioResponse(i, template, response);

                        var latencyNanos = Math.max(0L, response.durationNanos());
                        var latencyMillis = LatencyStatsCalculator.nanosToMillis(latencyNanos);
                        var elapsedSinceStartMillis = LatencyStatsCalculator.nanosToMillis(Math.max(0L, callEnd - t0));

                        var observedBranch = response.executionBranch().orElseThrow();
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

                    var samplesWithMovingAvg = LatencyStatsCalculator.attachMovingAverages(
                            rawSamples,
                            config.movingAverageWindow()
                    );
                    var movingAvgSeries = samplesWithMovingAvg.stream()
                            .map(RequestSample::movingAverageMillis)
                            .toList();
                    var latencyStats = LatencyStatsCalculator.calculateFromSamples(samplesWithMovingAvg);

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
                    requestGracefulShutdownQuietly(probeClient);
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
        var expectedStatus = template.expectedHttpStatus();
        var actualStatus = response.statusCode();
        if (actualStatus != expectedStatus) {
            throw new IllegalStateException(
                    "Unexpected HTTP status for scenario #" + sequenceIndex
                            + " (" + template.httpMethod() + " " + template.requestPath()
                            + ", expectedBranch=" + template.branch() + "): expected "
                            + expectedStatus + " but got " + actualStatus
            );
        }

        var expectedBranch = template.branch();
        var observedBranch = response.executionBranch().orElseThrow(() ->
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
            TargetProcessLauncher.TargetProcessHandle handle,
            long t0,
            Duration pollInterval,
            Duration startupTimeout
    ) throws InterruptedException {
        var deadlineNanos = t0 + startupTimeout.toNanos();
        var pollParkNanos = pollInterval.toNanos();
        var state = new ProbeAttemptState();

        while (System.nanoTime() <= deadlineNanos) {
            state.attempts++;
            try {
                var response = probeClient.checkHealth();
                state.lastStatus = response.statusCode();
                if (state.lastStatus == 200) {
                    var t1 = System.nanoTime();
                    if (t1 <= deadlineNanos) {
                        return new ReadinessProbeOutcome(t1, state.attempts, response.body().orElse(null));
                    }
                    break;
                }
            } catch (UncheckedIOException uio) {
                state.lastError = uio.getCause() != null ? uio.getCause() : uio;
            } catch (IllegalStateException ex) {
                if (ex.getCause() instanceof InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ie;
                }
                state.lastError = ex;
            }

            if (!handle.isAlive()) {
                var diag = handle.diagnostics();
                throw new IllegalStateException(
                        buildPrematureExitMessage(state.attempts, state.lastStatus, diag),
                        state.lastError);
            }

            var remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                break;
            }
            LockSupport.parkNanos(Math.min(pollParkNanos, remainingNanos));
            if (Thread.interrupted()) {
                throw new InterruptedException("Interrupted while polling /api/health for cold-start TTFR");
            }
        }

        var diag = handle.diagnostics();
        var suffix = (diag == null || diag.isBlank()) ? "" : "\nProcess output:\n" + diag;
        var healthUri = probeClient.baseUri().resolve(ApiPaths.HEALTH);
        throw new IllegalStateException(
                "Timed out after " + startupTimeout.toMillis() + " ms (" + state.attempts
                        + " polls, lastStatus=" + state.lastStatus + ") waiting for 200 OK from " + healthUri
                        + suffix,
                state.lastError
        );
    }

    private static final class ProbeAttemptState {
        int attempts;
        int lastStatus = -1;
        @Nullable Throwable lastError;
    }

    private static String buildPrematureExitMessage(int attempts, int lastStatus, @Nullable String diagnostics) {
        var base = "Target process exited prematurely before /api/health returned 200 OK (polls="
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
        for (var template : scenarioSequence) {
            if (template.hasRequestBody()) {
                objectMapper.writeValueAsString(template.requestBody());
            }
        }
        var warmupHealthBytes = objectMapper.writeValueAsBytes(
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

        var client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(HEALTH_PROBE_TIMEOUT)
                .build();
        // Complete a full local HTTP exchange through StoreApiClient.checkHealth() so HttpClient response
        // handling and StoreApiClient/ClientHttpCodec result processing are warm prior to either run's t0.
        var warmupServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        try {
            warmupServer.createContext(ApiPaths.HEALTH, exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, warmupHealthBytes.length);
                try (var os = exchange.getResponseBody()) {
                    os.write(warmupHealthBytes);
                }
            });
            warmupServer.start();
            var warmupBaseUri = URI.create("http://127.0.0.1:" + warmupServer.getAddress().getPort());
            try (var warmupClient = StoreApiClient.builder(warmupBaseUri)
                    .httpClient(client)
                    .objectMapper(objectMapper)
                    .requestTimeout(HEALTH_PROBE_TIMEOUT)
                    .closeHttpClientOnClose(false)
                    .build()) {
                var warmupResult = warmupClient.checkHealth();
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
            @Nullable HealthMetadataResponse healthMetadata
    ) {
    }
}
