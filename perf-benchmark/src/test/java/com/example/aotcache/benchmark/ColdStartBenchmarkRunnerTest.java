package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.TargetProcessLauncher.PreparedTarget;
import com.example.aotcache.benchmark.TargetProcessLauncher.TargetProcessHandle;
import com.example.aotcache.client.scenario.BranchDistributionSpec;
import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.contract.ReservationStatus;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ColdStartBenchmarkRunnerTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-07-01T12:00:00Z");

    @Test
    void measuresColdStartTtfrAndIdenticalWeightedCallSequencesInCompareMode(@TempDir Path tempDir) throws Exception {
        FakeServerLauncher launcher = new FakeServerLauncher(3, 1);
        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(launcher);

        BenchmarkConfig config = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.COMPARE,
                tempDir.resolve("store-app.aot"),
                tempDir.resolve("reports"),
                40,
                123456L,
                5,
                Duration.ofMillis(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        BenchmarkSuiteResult suite = runner.runSuite(config);

        assertThat(suite.mode()).isEqualTo(AotMode.COMPARE);
        assertThat(suite.runs()).hasSize(2);
        assertThat(suite.comparison()).isNotNull();

        BenchmarkRunResult baseline = suite.baselineRun().orElseThrow();
        BenchmarkRunResult aotCache = suite.aotCacheRun().orElseThrow();

        assertThat(baseline.aotCacheEnabled()).isFalse();
        assertThat(aotCache.aotCacheEnabled()).isTrue();

        // Baseline required 3 initial 503 polls before 200 OK => at least 4 health poll attempts.
        assertThat(baseline.healthPollAttempts()).isGreaterThanOrEqualTo(4);
        // AOTCache required 1 initial 503 poll before 200 OK => at least 2 health poll attempts.
        assertThat(aotCache.healthPollAttempts()).isGreaterThanOrEqualTo(2);

        assertThat(baseline.ttfrNanos()).isPositive();
        assertThat(aotCache.ttfrNanos()).isPositive();
        assertThat(baseline.healthMetadata()).isNotNull();
        assertThat(baseline.healthMetadata().aotCacheActive()).isFalse();
        assertThat(aotCache.healthMetadata()).isNotNull();
        assertThat(aotCache.healthMetadata().aotCacheActive()).isTrue();

        List<BranchScenarioTemplate> expectedTemplates = BranchDistributionSpec.sampleScenarioSequence(40, 123456L);
        List<ExecutionBranch> expectedSequence = expectedTemplates.stream()
                .map(BranchScenarioTemplate::branch)
                .toList();
        assertThat(baseline.samples()).hasSize(40);
        assertThat(aotCache.samples()).hasSize(40);

        List<ExecutionBranch> baselineBranches = baseline.samples().stream()
                .map(RequestSample::expectedBranch)
                .toList();
        List<ExecutionBranch> aotBranches = aotCache.samples().stream()
                .map(RequestSample::expectedBranch)
                .toList();

        assertThat(baselineBranches).isEqualTo(expectedSequence);
        assertThat(aotBranches).isEqualTo(expectedSequence);

        // Verify exact same request paths and X-Execution-Branch headers & expected HTTP statuses across both runs.
        for (int i = 0; i < 40; i++) {
            RequestSample baselineSample = baseline.samples().get(i);
            RequestSample aotSample = aotCache.samples().get(i);
            assertThat(baselineSample.sequenceIndex()).isEqualTo(i);
            assertThat(baselineSample.observedBranch()).isEqualTo(baselineSample.expectedBranch());
            assertThat(baselineSample.category()).isEqualTo(baselineSample.expectedBranch().category());
            assertThat(baselineSample.httpStatus()).isEqualTo(baselineSample.expectedHttpStatus());
            assertThat(baselineSample.latencyNanos()).isPositive();
            assertThat(baselineSample.movingAverageMillis()).isPositive();

            assertThat(aotSample.sequenceIndex()).isEqualTo(i);
            assertThat(aotSample.requestPath()).isEqualTo(baselineSample.requestPath());
            assertThat(aotSample.httpMethod()).isEqualTo(baselineSample.httpMethod());
            assertThat(aotSample.observedBranch()).isEqualTo(aotSample.expectedBranch());
        }

        // Verify both servers received /actuator/shutdown and closed cleanly.
        assertThat(launcher.instances()).hasSize(2);
        for (FakeServerInstance instance : launcher.instances()) {
            assertThat(instance.shutdownEndpointInvoked.get()).isTrue();
            assertThat(instance.closed.get()).isTrue();
        }
    }

    @Test
    void setupFailureAbortsTrialBeforeServerLaunch(@TempDir Path tempDir) {
        TargetProcessLauncher launcher = (config, aot) -> {
            throw new IOException("setup failed");
        };
        var config = new BenchmarkConfig(tempDir.resolve("app.jar"), AotMode.FALSE, null,
                tempDir.resolve("reports"), 0, 1, 1, Duration.ofMillis(2), Duration.ofSeconds(5),
                Duration.ofSeconds(5), BenchmarkConfig.currentJavaExecutable(), List.of());
        assertThatThrownBy(() -> new ColdStartBenchmarkRunner(launcher).runSingle(config, false))
                .isInstanceOf(IOException.class).hasMessageContaining("setup failed");
    }

    @Test
    void preparedResourcesAreClosedWhenServerStartFails(@TempDir Path tempDir) {
        var closed = new AtomicBoolean();
        TargetProcessLauncher launcher = (config, aot) -> new PreparedTarget() {
            @Override
            public URI baseUri() {
                return URI.create("http://127.0.0.1:1234");
            }

            @Override
            public TargetProcessHandle start() throws IOException {
                throw new IOException("launch failed");
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };
        var config = new BenchmarkConfig(tempDir.resolve("app.jar"), AotMode.FALSE, null,
                tempDir.resolve("reports"), 0, 1, 1, Duration.ofMillis(2), Duration.ofSeconds(5),
                Duration.ofSeconds(5), BenchmarkConfig.currentJavaExecutable(), List.of());
        assertThatThrownBy(() -> new ColdStartBenchmarkRunner(launcher).runSingle(config, false))
                .isInstanceOf(IOException.class).hasMessageContaining("launch failed");
        assertThat(closed).isTrue();
    }

    @Test
    void setupFinishesBeforeRecordedStartAndServerLaunch(@TempDir Path tempDir) throws Exception {
        var setup = new StoreJarProcessLauncher(Path.of(System.getProperty("store.db.setup.jar")),
                Duration.ofSeconds(60), tempDir);
        var server = new FakeServerLauncher(0, 0);
        var setupFinished = new java.util.concurrent.atomic.AtomicReference<Instant>();
        TargetProcessLauncher launcher = (config, aot) -> {
            var database = setup.prepare(config, aot);
            setupFinished.set(Instant.now());
            var target = server.prepare(config, aot);
            return new PreparedTarget() {
                @Override
                public URI baseUri() {
                    return target.baseUri();
                }

                @Override
                public TargetProcessHandle start() throws IOException {
                    assertThat(setupFinished.get()).isNotNull();
                    return target.start();
                }

                @Override
                public void close() {
                    target.close();
                    database.close();
                }
            };
        };
        var config = new BenchmarkConfig(tempDir.resolve("app.jar"), AotMode.FALSE, null,
                tempDir.resolve("reports"), 0, 1, 1, Duration.ofMillis(2), Duration.ofSeconds(5),
                Duration.ofSeconds(5), BenchmarkConfig.currentJavaExecutable(), List.of());
        var result = new ColdStartBenchmarkRunner(launcher).runSingle(config, false);
        assertThat(result.startedAt()).isAfterOrEqualTo(setupFinished.get());
        assertThat(server.instances()).hasSize(1);
    }

    @Test
    void executesFullEndToEndBenchmarkAndExportsCsvAndJson(@TempDir Path tempDir) throws Exception {
        FakeServerLauncher launcher = new FakeServerLauncher(1, 0);
        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(launcher);
        BenchmarkDataExporter exporter = new BenchmarkDataExporter();
        Path reportDir = tempDir.resolve("perf-reports");

        BenchmarkConfig config = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.COMPARE,
                tempDir.resolve("store-app.aot"),
                reportDir,
                20,
                2027L,
                4,
                Duration.ofMillis(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        var artifacts = PerfBenchmarkMain.executeAndExport(config, runner, exporter, null);
        assertThat(artifacts.metricsCsv()).exists();
        assertThat(artifacts.summaryJson()).exists();

        BenchmarkSuiteResult parsed = ContractJson.mapper()
                .readValue(artifacts.summaryJson().toFile(), BenchmarkSuiteResult.class);
        assertThat(parsed.mode()).isEqualTo(AotMode.COMPARE);
        assertThat(parsed.runs()).hasSize(2);
        assertThat(parsed.baselineRun().orElseThrow().samples()).hasSize(20);
        assertThat(parsed.aotCacheRun().orElseThrow().samples()).hasSize(20);
    }

    @Test
    void runsSingleModeFalseOrTrueCleanly(@TempDir Path tempDir) throws Exception {
        FakeServerLauncher launcher = new FakeServerLauncher(0, 0);
        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(launcher);

        BenchmarkConfig falseConfig = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.FALSE,
                null,
                tempDir.resolve("reports-false"),
                15,
                99L,
                4,
                Duration.ofMillis(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );
        BenchmarkSuiteResult falseSuite = runner.runSuite(falseConfig);
        assertThat(falseSuite.runs()).hasSize(1);
        assertThat(falseSuite.runs().getFirst().aotCacheEnabled()).isFalse();
        assertThat(falseSuite.comparison()).isNull();

        BenchmarkConfig trueConfig = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.TRUE,
                tempDir.resolve("store-app.aot"),
                tempDir.resolve("reports-true"),
                15,
                99L,
                4,
                Duration.ofMillis(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );
        BenchmarkSuiteResult trueSuite = runner.runSuite(trueConfig);
        assertThat(trueSuite.runs()).hasSize(1);
        assertThat(trueSuite.runs().getFirst().aotCacheEnabled()).isTrue();
        assertThat(trueSuite.comparison()).isNull();
    }

    @Test
    void guaranteesTargetHandleCleanupWhenHealthCheckTimesOut(@TempDir Path tempDir) {
        AtomicBoolean handleClosed = new AtomicBoolean(false);
        TargetProcessLauncher neverReadyLauncher = (config, aotCacheEnabled) -> {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(ApiPaths.HEALTH, exchange -> {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
            });
            URI baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            return new PreparedTarget() {
                @Override
                public URI baseUri() {
                    return baseUri;
                }

                @Override
                public TargetProcessHandle start() {
                    server.start();
                    return new TargetProcessHandle() {
                        @Override
                        public URI baseUri() {
                            return baseUri;
                        }

                        @Override
                        public boolean isAlive() {
                            return !handleClosed.get();
                        }

                        @Override
                        public String diagnostics() {
                            return "simulated startup hang";
                        }

                        @Override
                        public void close() {
                            handleClosed.set(true);
                            server.stop(0);
                        }
                    };
                }
            };
        };

        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(neverReadyLauncher);
        BenchmarkConfig shortTimeoutConfig = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.FALSE,
                null,
                tempDir.resolve("reports"),
                5,
                1L,
                3,
                Duration.ofMillis(5),
                Duration.ofMillis(40),
                Duration.ofSeconds(1),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        assertThatThrownBy(() -> runner.runSuite(shortTimeoutConfig))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Timed out")
                .hasMessageContaining("simulated startup hang");

        assertThat(handleClosed.get()).isTrue();
    }

    @Test
    void failsFastAndCleansUpChildProcessWhenStoreJarProcessExitsPrematurely(@TempDir Path tempDir) {
        Path nonExistentJar = tempDir.resolve("missing-app.jar");
        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(new StoreJarProcessLauncher());
        BenchmarkConfig config = new BenchmarkConfig(
                nonExistentJar,
                AotMode.FALSE,
                null,
                tempDir.resolve("reports"),
                3,
                7L,
                2,
                Duration.ofMillis(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(1),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        assertThatThrownBy(() -> runner.runSuite(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exited prematurely");
    }

    @Test
    void rejectsHealthReadinessResponseCompletedAfterStartupTimeout(@TempDir Path tempDir) {
        AtomicBoolean handleClosed = new AtomicBoolean(false);
        TargetProcessLauncher slowHealthLauncher = (config, aotCacheEnabled) -> {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(ApiPaths.HEALTH, exchange -> {
                try {
                    Thread.sleep(70L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                HealthMetadataResponse payload = new HealthMetadataResponse(
                        "UP", 10L, 20L, 15L, "27", null, null, false, List.of()
                );
                FakeServerInstance.respondJson(exchange, 200, null, payload);
            });
            URI baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            return new PreparedTarget() {
                @Override
                public URI baseUri() {
                    return baseUri;
                }

                @Override
                public TargetProcessHandle start() {
                    server.start();
                    return new TargetProcessHandle() {
                        @Override
                        public URI baseUri() {
                            return baseUri;
                        }

                        @Override
                        public boolean isAlive() {
                            return !handleClosed.get();
                        }

                        @Override
                        public String diagnostics() {
                            return "late 200 health response";
                        }

                        @Override
                        public void close() {
                            handleClosed.set(true);
                            server.stop(0);
                        }
                    };
                }
            };
        };

        ColdStartBenchmarkRunner runner = new ColdStartBenchmarkRunner(slowHealthLauncher);
        BenchmarkConfig config = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.FALSE,
                null,
                tempDir.resolve("reports"),
                2,
                1L,
                2,
                Duration.ofMillis(2),
                Duration.ofMillis(25),
                Duration.ofSeconds(1),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        assertThatThrownBy(() -> runner.runSuite(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Timed out")
                .hasMessageContaining("late 200 health response");
        assertThat(handleClosed.get()).isTrue();
    }

    @Test
    void rejectsScenarioResponsesWithUnexpectedStatusOrMissingOrMismatchedBranch(@TempDir Path tempDir) {
        BenchmarkConfig config = new BenchmarkConfig(
                tempDir.resolve("store-app.jar"),
                AotMode.FALSE,
                null,
                tempDir.resolve("reports"),
                3,
                42L,
                2,
                Duration.ofMillis(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                BenchmarkConfig.currentJavaExecutable(),
                List.of()
        );

        // 1) Unexpected 500 status
        ColdStartBenchmarkRunner statusMismatchRunner = new ColdStartBenchmarkRunner(
                faultyScenarioLauncher(500, ExecutionBranch.CATALOG_FAST_HOT_LIST)
        );
        assertThatThrownBy(() -> statusMismatchRunner.runSuite(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unexpected HTTP status for scenario #0")
                .hasMessageContaining("500");

        // 2) Missing X-Execution-Branch header on expected status
        ExecutionBranch firstExpectedBranch = BranchDistributionSpec.sampleScenarioSequence(3, 42L)
                .getFirst()
                .branch();
        ColdStartBenchmarkRunner missingBranchRunner = new ColdStartBenchmarkRunner(
                faultyScenarioLauncher(firstExpectedBranch.expectedHttpStatus(), null)
        );
        assertThatThrownBy(() -> missingBranchRunner.runSuite(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing X-Execution-Branch header for scenario #0");

        // 3) Mismatched X-Execution-Branch header on expected status
        ExecutionBranch wrongBranch = firstExpectedBranch == ExecutionBranch.CATALOG_FAST_HOT_LIST
                ? ExecutionBranch.CATALOG_FILTERED_SORTED
                : ExecutionBranch.CATALOG_FAST_HOT_LIST;
        ColdStartBenchmarkRunner wrongBranchRunner = new ColdStartBenchmarkRunner(
                faultyScenarioLauncher(firstExpectedBranch.expectedHttpStatus(), wrongBranch)
        );
        assertThatThrownBy(() -> wrongBranchRunner.runSuite(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Mismatched X-Execution-Branch for scenario #0")
                .hasMessageContaining(wrongBranch.name());
    }

    private static TargetProcessLauncher faultyScenarioLauncher(int scenarioStatus, ExecutionBranch headerBranch) {
        return (config, aotCacheEnabled) -> {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext(ApiPaths.HEALTH, exchange -> {
                HealthMetadataResponse payload = new HealthMetadataResponse(
                        "UP", 10L, 20L, 15L, "27", null, null, false, List.of()
                );
                FakeServerInstance.respondJson(exchange, 200, null, payload);
            });
            server.createContext(ApiPaths.ACTUATOR_SHUTDOWN, exchange ->
                    FakeServerInstance.respondJson(exchange, 200, null, Map.of("message", "Shutting down")));
            server.createContext("/api/", exchange -> {
                if (scenarioStatus >= 400) {
                    ApiErrorResponse err = new ApiErrorResponse(
                            "FAULT",
                            "Simulated failure",
                            scenarioStatus,
                            exchange.getRequestURI().getPath(),
                            headerBranch,
                            FIXED_INSTANT,
                            Map.of()
                    );
                    FakeServerInstance.respondJson(exchange, scenarioStatus, headerBranch, err);
                } else {
                    FakeServerInstance.respondRawJson(exchange, scenarioStatus, headerBranch, "");
                }
            });
            URI baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            AtomicBoolean closed = new AtomicBoolean(false);
            return new PreparedTarget() {
                @Override
                public URI baseUri() {
                    return baseUri;
                }

                @Override
                public TargetProcessHandle start() {
                    server.start();
                    return new TargetProcessHandle() {
                        @Override
                        public URI baseUri() {
                            return baseUri;
                        }

                        @Override
                        public boolean isAlive() {
                            return !closed.get();
                        }

                        @Override
                        public void close() {
                            if (closed.compareAndSet(false, true)) {
                                server.stop(0);
                            }
                        }
                    };
                }
            };
        };
    }

    private static final class FakeServerLauncher implements TargetProcessLauncher {

        private final int baselineInitial503Count;
        private final int aotInitial503Count;
        private final List<FakeServerInstance> instances = new CopyOnWriteArrayList<>();

        private FakeServerLauncher(int baselineInitial503Count, int aotInitial503Count) {
            this.baselineInitial503Count = baselineInitial503Count;
            this.aotInitial503Count = aotInitial503Count;
        }

        List<FakeServerInstance> instances() {
            return Collections.unmodifiableList(new ArrayList<>(instances));
        }

        @Override
        public PreparedTarget prepare(BenchmarkConfig config, boolean aotCacheEnabled) throws IOException {
            int initialFailures = aotCacheEnabled ? aotInitial503Count : baselineInitial503Count;
            FakeServerInstance instance = new FakeServerInstance(aotCacheEnabled, initialFailures);
            instances.add(instance);
            return instance;
        }
    }

    private static final class FakeServerInstance implements PreparedTarget, TargetProcessHandle {

        private final HttpServer server;
        private final URI baseUri;
        private final AtomicInteger healthPolls = new AtomicInteger();
        private final AtomicBoolean shutdownEndpointInvoked = new AtomicBoolean(false);
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private FakeServerInstance(boolean aotCacheEnabled, int initial503Polls) throws IOException {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            this.baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

            server.createContext(ApiPaths.HEALTH, exchange -> {
                int attempt = healthPolls.incrementAndGet();
                if (attempt <= initial503Polls) {
                    respondRawJson(exchange, 503, null, "{\"status\":\"STARTING\"}");
                    return;
                }
                HealthMetadataResponse payload = new HealthMetadataResponse(
                        "UP",
                        1000L,
                        2000L,
                        1050L,
                        "27",
                        "jdbc:h2:file:./build/data/store-db/retail",
                        "org.h2.Driver",
                        aotCacheEnabled,
                        aotCacheEnabled ? List.of("-XX:AOTCache=store-app.aot") : List.of()
                );
                respondJson(exchange, 200, null, payload);
            });

            server.createContext(ApiPaths.ACTUATOR_SHUTDOWN, exchange -> {
                shutdownEndpointInvoked.set(true);
                respondJson(exchange, 200, null, Map.of("message", "Shutting down"));
            });

            server.createContext("/api/", this::handleDomainRequest);
        }

        private void handleDomainRequest(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            byte[] requestBytes = exchange.getRequestBody().readAllBytes();

            ExecutionBranch branch = resolveBranch(path, query, exchange, requestBytes);
            int status = branch.expectedHttpStatus();
            if (branch.isErrorBranch()) {
                ApiErrorResponse error = new ApiErrorResponse(
                        branch.name(),
                        "Simulated error for " + branch.name(),
                        status,
                        path,
                        branch,
                        FIXED_INSTANT,
                        Map.of()
                );
                respondJson(exchange, status, branch, error);
            } else {
                respondJson(exchange, status, branch, sampleSuccessPayload(branch));
            }
        }

        private ExecutionBranch resolveBranch(
                String path,
                String query,
                HttpExchange exchange,
                byte[] requestBytes
        ) throws IOException {
            if (ApiPaths.PRODUCTS.equals(path)) {
                if (query != null && query.contains("category=")) {
                    return ExecutionBranch.CATALOG_FILTERED_SORTED;
                }
                return ExecutionBranch.CATALOG_FAST_HOT_LIST;
            }
            if (path.startsWith(ApiPaths.PRODUCTS + "/")) {
                if (path.endsWith(BranchScenarioTemplate.SEED_DISCONTINUED_SKU)) {
                    return ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;
                }
                if (path.endsWith(BranchScenarioTemplate.SEED_MISSING_SKU)) {
                    return ExecutionBranch.PRODUCT_NOT_FOUND;
                }
                return ExecutionBranch.PRODUCT_DETAIL_ACTIVE;
            }
            if (ApiPaths.PRICING_QUOTE.equals(path)) {
                PriceQuoteRequest req = ContractJson.mapper().readValue(requestBytes, PriceQuoteRequest.class);
                if (BranchScenarioTemplate.SEED_EXPIRED_PROMO_CODE.equals(req.promoCode())) {
                    return ExecutionBranch.QUOTE_PROMO_REJECTED;
                }
                if (req.promoCode() != null) {
                    return ExecutionBranch.QUOTE_PROMO_APPLIED;
                }
                if (req.customerTier().isVipOrHigher()) {
                    return ExecutionBranch.QUOTE_VIP_TIER;
                }
                if (req.items().getFirst().quantity() >= 5) {
                    return ExecutionBranch.QUOTE_BULK_DISCOUNT;
                }
                return ExecutionBranch.QUOTE_STANDARD;
            }
            if (ApiPaths.INVENTORY_RESERVE.equals(path)) {
                InventoryReserveRequest req = ContractJson.mapper().readValue(requestBytes, InventoryReserveRequest.class);
                if (BranchScenarioTemplate.SEED_OUT_OF_STOCK_SKU.equals(req.sku())) {
                    return ExecutionBranch.RESERVE_OUT_OF_STOCK;
                }
                if (req.allowPartial()) {
                    return ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
                }
                return ExecutionBranch.RESERVE_FULL;
            }
            if (path.startsWith("/api/inventory/")) {
                if (path.endsWith(BranchScenarioTemplate.SEED_LOW_STOCK_SKU)) {
                    return ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
                }
                return ExecutionBranch.INVENTORY_IN_STOCK;
            }
            if (path.startsWith(ApiPaths.ORDERS + "/")) {
                return path.equals(ApiPaths.orderById(BranchScenarioTemplate.SEED_ORDER_ID))
                        ? ExecutionBranch.ORDER_FOUND
                        : ExecutionBranch.ORDER_NOT_FOUND;
            }
            if (ApiPaths.ORDERS.equals(path)) {
                String idemKey = exchange.getRequestHeaders().getFirst(ApiHeaders.IDEMPOTENCY_KEY);
                if (BranchScenarioTemplate.SEED_REPLAY_IDEMPOTENCY_KEY.equals(idemKey)) {
                    return ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
                }
                CreateOrderRequest req = ContractJson.mapper().readValue(requestBytes, CreateOrderRequest.class);
                if (req.paymentToken().isBlank() || req.items().getFirst().quantity() <= 0) {
                    return ExecutionBranch.ORDER_VALIDATION_ERROR;
                }
                if (BranchScenarioTemplate.SEED_OUT_OF_STOCK_SKU.equals(req.items().getFirst().sku())) {
                    return ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
                }
                if (req.expeditedShipping()) {
                    return ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
                }
                return ExecutionBranch.ORDER_CREATED_STANDARD;
            }
            throw new IllegalArgumentException("Unexpected path: " + path);
        }

        private static Object sampleSuccessPayload(ExecutionBranch branch) {
            return switch (branch) {
                case CATALOG_FAST_HOT_LIST, CATALOG_FILTERED_SORTED -> new CatalogPageResponse(
                        List.of(new ProductSummaryResponse(
                                BranchScenarioTemplate.SEED_ACTIVE_SKU,
                                "Pro Wireless Mouse",
                                "ELECTRONICS",
                                new BigDecimal("79.99"),
                                ProductStatus.ACTIVE,
                                true,
                                95,
                                400
                        )),
                        1L,
                        branch == ExecutionBranch.CATALOG_FILTERED_SORTED ? "ELECTRONICS" : null,
                        null,
                        null,
                        ProductSort.POPULARITY,
                        branch == ExecutionBranch.CATALOG_FAST_HOT_LIST
                );
                case PRODUCT_DETAIL_ACTIVE, PRODUCT_DETAIL_DISCONTINUED -> new ProductDetailResponse(
                        branch == ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED
                                ? BranchScenarioTemplate.SEED_DISCONTINUED_SKU
                                : BranchScenarioTemplate.SEED_ACTIVE_SKU,
                        "Retail Item",
                        "Benchmark product detail",
                        "ELECTRONICS",
                        new BigDecimal("99.99"),
                        branch == ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED
                                ? ProductStatus.DISCONTINUED
                                : ProductStatus.ACTIVE,
                        true,
                        90,
                        branch == ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED ? 0 : 250,
                        false,
                        branch == ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED
                                ? List.of(BranchScenarioTemplate.SEED_ACTIVE_SKU)
                                : List.of()
                );
                case QUOTE_STANDARD, QUOTE_VIP_TIER, QUOTE_PROMO_APPLIED, QUOTE_BULK_DISCOUNT -> new PriceQuoteResponse(
                        "cust-bench",
                        CustomerTier.STANDARD,
                        branch == ExecutionBranch.QUOTE_PROMO_APPLIED ? BranchScenarioTemplate.SEED_VALID_PROMO_CODE : null,
                        branch,
                        List.of(new QuoteLineBreakdown(
                                BranchScenarioTemplate.SEED_ACTIVE_SKU,
                                "Pro Wireless Mouse",
                                1,
                                new BigDecimal("79.99"),
                                new BigDecimal("79.99"),
                                BigDecimal.ZERO,
                                new BigDecimal("79.99")
                        )),
                        new BigDecimal("79.99"),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        new BigDecimal("5.99"),
                        new BigDecimal("6.40"),
                        new BigDecimal("92.38"),
                        "USD",
                        FIXED_INSTANT
                );
                case INVENTORY_IN_STOCK, INVENTORY_LOW_STOCK_ALERT -> new InventoryStatusResponse(
                        branch == ExecutionBranch.INVENTORY_LOW_STOCK_ALERT
                                ? BranchScenarioTemplate.SEED_LOW_STOCK_SKU
                                : BranchScenarioTemplate.SEED_ACTIVE_SKU,
                        branch == ExecutionBranch.INVENTORY_LOW_STOCK_ALERT ? 2 : 500,
                        0,
                        10,
                        branch == ExecutionBranch.INVENTORY_LOW_STOCK_ALERT,
                        FIXED_INSTANT
                );
                case RESERVE_FULL, RESERVE_PARTIAL_ALLOWED -> new InventoryReserveResponse(
                        "res-bench-1",
                        BranchScenarioTemplate.SEED_ACTIVE_SKU,
                        2,
                        branch == ExecutionBranch.RESERVE_PARTIAL_ALLOWED ? 1 : 2,
                        100,
                        branch == ExecutionBranch.RESERVE_PARTIAL_ALLOWED
                                ? ReservationStatus.RESERVED_PARTIAL
                                : ReservationStatus.RESERVED_FULL,
                        FIXED_INSTANT.plusSeconds(300)
                );
                case ORDER_CREATED_STANDARD, ORDER_CREATED_EXPEDITED_VIP, ORDER_IDEMPOTENT_REPLAY, ORDER_FOUND -> new OrderResponse(
                        BranchScenarioTemplate.SEED_ORDER_ID,
                        BranchScenarioTemplate.SEED_REPLAY_IDEMPOTENCY_KEY,
                        branch == ExecutionBranch.ORDER_IDEMPOTENT_REPLAY,
                        "cust-bench",
                        CustomerTier.STANDARD,
                        OrderStatus.CONFIRMED,
                        branch == ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP,
                        10,
                        List.of(new OrderLineResponse(
                                BranchScenarioTemplate.SEED_ACTIVE_SKU,
                                "Pro Wireless Mouse",
                                1,
                                new BigDecimal("79.99"),
                                new BigDecimal("79.99")
                        )),
                        new BigDecimal("79.99"),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        new BigDecimal("6.40"),
                        new BigDecimal("86.39"),
                        FIXED_INSTANT
                );
                default -> throw new IllegalStateException("Unexpected success branch: " + branch);
            };
        }

        private static void respondJson(
                HttpExchange exchange,
                int status,
                ExecutionBranch branch,
                Object body
        ) throws IOException {
            String rawJson = ContractJson.mapper().writeValueAsString(body);
            respondRawJson(exchange, status, branch, rawJson);
        }

        private static void respondRawJson(
                HttpExchange exchange,
                int status,
                ExecutionBranch branch,
                String rawJson
        ) throws IOException {
            byte[] bytes = rawJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            if (branch != null) {
                exchange.getResponseHeaders().set(ApiHeaders.EXECUTION_BRANCH, branch.headerValue());
            }
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }

        @Override
        public URI baseUri() {
            return baseUri;
        }

        @Override
        public TargetProcessHandle start() {
            server.start();
            return this;
        }

        @Override
        public boolean isAlive() {
            return !closed.get();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                server.stop(0);
            }
        }
    }
}
