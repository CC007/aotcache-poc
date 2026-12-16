package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.BenchmarkSuiteResult.ComparisonSummary;
import com.example.aotcache.benchmark.LatencyStatsCalculator.LatencySummaryStats;
import com.example.aotcache.benchmark.TargetProcessLauncher.PreparedTarget;
import com.example.aotcache.benchmark.TargetProcessLauncher.TargetProcessHandle;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.BranchDistributionSpec;
import com.example.aotcache.contract.BranchScenarioTemplate;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

/**
 * Cold-start benchmark runner measuring exact nanosecond Time-Until-First-Response (TTFR) on
 * {@code GET /api/health} followed immediately by a deterministic weighted API call sequence sampled
 * from {@link BranchDistributionSpec}.
 */
public final class ColdStartBenchmarkRunner {

    public static final String ACTUATOR_SHUTDOWN_PATH = "/actuator/shutdown";

    private static final Duration HEALTH_PROBE_TIMEOUT = Duration.ofMillis(250);
    private static final Duration SHUTDOWN_REQUEST_TIMEOUT = Duration.ofSeconds(3);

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
     * followed by cold AOTCache using the exact same deterministic request sequence).
     */
    public BenchmarkSuiteResult runSuite(BenchmarkConfig config) throws IOException, InterruptedException {
        Objects.requireNonNull(config, "config");

        List<PreparedScenarioCall> preparedCalls = prepareScenarioCalls(config.requestCount(), config.seed());
        HttpClient httpClient = createPreWarmedHttpClient();

        List<BenchmarkRunResult> runs = new ArrayList<>(2);
        BenchmarkRunResult baselineRun = null;
        BenchmarkRunResult aotRun = null;

        if (config.aotMode().runsBaseline()) {
            baselineRun = executeSingleColdRun(config, false, preparedCalls, httpClient);
            runs.add(baselineRun);
        }
        if (config.aotMode().runsAotCache()) {
            aotRun = executeSingleColdRun(config, true, preparedCalls, httpClient);
            runs.add(aotRun);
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
        List<PreparedScenarioCall> preparedCalls = prepareScenarioCalls(config.requestCount(), config.seed());
        HttpClient httpClient = createPreWarmedHttpClient();
        return executeSingleColdRun(config, aotCacheEnabled, preparedCalls, httpClient);
    }

    private BenchmarkRunResult executeSingleColdRun(
            BenchmarkConfig config,
            boolean aotCacheEnabled,
            List<PreparedScenarioCall> preparedCalls,
            HttpClient httpClient
    ) throws IOException, InterruptedException {
        PreparedTarget preparedTarget = processLauncher.prepare(config, aotCacheEnabled);
        URI baseUri = preparedTarget.baseUri();

        // Pre-build health probe, shutdown request, and all N HTTP requests BEFORE t0 so zero parent-JVM
        // URI/request allocation or JSON serialization overhead skews TTFR or initial request latencies.
        HttpRequest healthRequest = HttpRequest.newBuilder(baseUri.resolve(ApiHeaders.HEALTH_PATH))
                .GET()
                .timeout(minDuration(HEALTH_PROBE_TIMEOUT, config.startupTimeout()))
                .header("Accept", "application/json")
                .build();

        HttpRequest shutdownRequest = HttpRequest.newBuilder(baseUri.resolve(ACTUATOR_SHUTDOWN_PATH))
                .POST(HttpRequest.BodyPublishers.noBody())
                .timeout(SHUTDOWN_REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .build();

        List<BoundScenarioCall> boundCalls = bindCallsToBaseUri(baseUri, preparedCalls, config.requestTimeout());

        Instant startedAt = Instant.now();
        TargetProcessHandle handle = null;
        try {
            long t0 = System.nanoTime();
            handle = preparedTarget.start();

            ReadinessProbeOutcome readiness = awaitFirstHealthResponse(
                    httpClient,
                    healthRequest,
                    handle,
                    t0,
                    config.pollInterval(),
                    config.startupTimeout()
            );

            long ttfrNanos = readiness.firstResponseNanoTime() - t0;
            double ttfrMillis = LatencyStatsCalculator.nanosToMillis(ttfrNanos);

            List<RequestSample> rawSamples = new ArrayList<>(boundCalls.size());
            EnumMap<ExecutionBranch, Long> branchCounts = new EnumMap<>(ExecutionBranch.class);
            for (ExecutionBranch branch : ExecutionBranch.values()) {
                branchCounts.put(branch, 0L);
            }

            for (BoundScenarioCall boundCall : boundCalls) {
                PreparedScenarioCall spec = boundCall.scenario();
                long callStart = System.nanoTime();
                HttpResponse<byte[]> response = httpClient.send(
                        boundCall.httpRequest(),
                        HttpResponse.BodyHandlers.ofByteArray()
                );
                long callEnd = System.nanoTime();

                long latencyNanos = Math.max(0L, callEnd - callStart);
                double latencyMillis = LatencyStatsCalculator.nanosToMillis(latencyNanos);
                double elapsedSinceStartMillis = LatencyStatsCalculator.nanosToMillis(callEnd - t0);

                ExecutionBranch observedBranch = parseExecutionBranchHeader(response);
                ExecutionBranch effectiveBranch = observedBranch != null ? observedBranch : spec.template().branch();
                branchCounts.merge(effectiveBranch, 1L, Long::sum);

                rawSamples.add(new RequestSample(
                        spec.sequenceIndex(),
                        spec.template().branch(),
                        observedBranch,
                        spec.template().domain(),
                        spec.template().httpMethod(),
                        spec.template().requestPath(),
                        response.statusCode(),
                        spec.template().expectedHttpStatus(),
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

            requestGracefulShutdownQuietly(httpClient, shutdownRequest);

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
                requestGracefulShutdownQuietly(httpClient, shutdownRequest);
                handle.close();
            }
        }
    }

    private ReadinessProbeOutcome awaitFirstHealthResponse(
            HttpClient httpClient,
            HttpRequest healthRequest,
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
                HttpResponse<byte[]> response = httpClient.send(
                        healthRequest,
                        HttpResponse.BodyHandlers.ofByteArray()
                );
                lastStatus = response.statusCode();
                if (lastStatus == 200) {
                    long t1 = System.nanoTime();
                    HealthMetadataResponse metadata = parseHealthMetadataQuietly(response.body());
                    return new ReadinessProbeOutcome(t1, attempts, metadata);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            } catch (IOException ex) {
                lastError = ex;
            }

            if (!handle.isAlive()) {
                // Perform one final immediate check in case response raced with shutdown, otherwise fail fast.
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
        throw new IllegalStateException(
                "Timed out after " + startupTimeout.toMillis() + " ms (" + attempts
                        + " polls, lastStatus=" + lastStatus + ") waiting for 200 OK from " + healthRequest.uri()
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

    private HealthMetadataResponse parseHealthMetadataQuietly(byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            return objectMapper.readValue(body, HealthMetadataResponse.class);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static ExecutionBranch parseExecutionBranchHeader(HttpResponse<?> response) {
        return response.headers()
                .firstValue(ApiHeaders.EXECUTION_BRANCH)
                .filter(val -> !val.isBlank())
                .map(val -> {
                    try {
                        return ExecutionBranch.fromHeaderValue(val);
                    } catch (IllegalArgumentException ignored) {
                        return null;
                    }
                })
                .orElse(null);
    }

    private static void requestGracefulShutdownQuietly(HttpClient httpClient, HttpRequest shutdownRequest) {
        try {
            httpClient.send(shutdownRequest, HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Best-effort graceful shutdown; TargetProcessHandle.close() guarantees process cleanup.
        }
    }

    private List<PreparedScenarioCall> prepareScenarioCalls(int count, long seed) throws IOException {
        List<ExecutionBranch> sampledBranches = BranchDistributionSpec.sampleSequence(count, seed);
        List<PreparedScenarioCall> calls = new ArrayList<>(sampledBranches.size());
        for (int i = 0; i < sampledBranches.size(); i++) {
            BranchScenarioTemplate template = BranchScenarioTemplate.forBranch(sampledBranches.get(i), i);
            byte[] serializedBody = template.hasRequestBody()
                    ? objectMapper.writeValueAsBytes(template.requestBody())
                    : null;
            calls.add(new PreparedScenarioCall(i, template, serializedBody));
        }
        // Also warm up Jackson deserialization path for HealthMetadataResponse before t0.
        objectMapper.readValue(
                "{\"status\":\"UP\",\"startupEpochMillis\":1,\"startupNanoTime\":1,\"readyEpochMillis\":1,"
                        + "\"javaVersion\":\"27\",\"aotCacheActive\":false,\"jvmAotArguments\":[]}"
                        .getBytes(StandardCharsets.UTF_8),
                HealthMetadataResponse.class
        );
        return calls;
    }

    private static List<BoundScenarioCall> bindCallsToBaseUri(
            URI baseUri,
            List<PreparedScenarioCall> preparedCalls,
            Duration requestTimeout
    ) {
        List<BoundScenarioCall> bound = new ArrayList<>(preparedCalls.size());
        for (PreparedScenarioCall call : preparedCalls) {
            BranchScenarioTemplate template = call.template();
            HttpRequest.Builder builder = HttpRequest.newBuilder(baseUri.resolve(template.requestPath()))
                    .timeout(requestTimeout)
                    .header("Accept", "application/json");

            for (Map.Entry<String, String> header : template.headers().entrySet()) {
                builder.header(header.getKey(), header.getValue());
            }

            if (call.serializedBody() != null) {
                builder.header("Content-Type", "application/json");
                builder.method(template.httpMethod(), HttpRequest.BodyPublishers.ofByteArray(call.serializedBody()));
            } else {
                builder.method(template.httpMethod(), HttpRequest.BodyPublishers.noBody());
            }

            bound.add(new BoundScenarioCall(call, builder.build()));
        }
        return bound;
    }

    private static HttpClient createPreWarmedHttpClient() {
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

    private record PreparedScenarioCall(
            int sequenceIndex,
            BranchScenarioTemplate template,
            byte[] serializedBody
    ) {
    }

    private record BoundScenarioCall(
            PreparedScenarioCall scenario,
            HttpRequest httpRequest
    ) {
    }

    private record ReadinessProbeOutcome(
            long firstResponseNanoTime,
            int attempts,
            HealthMetadataResponse healthMetadata
    ) {
    }
}
