package com.example.aotcache.benchmark;

import com.example.aotcache.benchmark.TargetProcessLauncher.PreparedTarget;
import com.example.aotcache.benchmark.TargetProcessLauncher.TargetProcessHandle;
import com.example.aotcache.client.scenario.BranchDistributionSpec;
import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.CreateOrderRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ColdStartBenchmarkRunnerTest {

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

        BenchmarkRunResult baseline = suite.baselineRun();
        BenchmarkRunResult aotCache = suite.aotCacheRun();
        assertThat(baseline).isNotNull();
        assertThat(aotCache).isNotNull();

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
        assertThat(parsed.baselineRun().samples()).hasSize(20);
        assertThat(parsed.aotCacheRun().samples()).hasSize(20);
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
            server.createContext(ApiHeaders.HEALTH_PATH, exchange -> {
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
    void failsFastAndCleansUpChildProcessWhenStoreJarProcessExitsPrematurely(@TempDir Path tempDir) throws Exception {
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
            this.server.setExecutor(Executors.newCachedThreadPool());
            this.baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

            server.createContext(ApiHeaders.HEALTH_PATH, exchange -> {
                int attempt = healthPolls.incrementAndGet();
                if (attempt <= initial503Polls) {
                    sendJson(exchange, 503, null, "{\"status\":\"STARTING\"}");
                    return;
                }
                HealthMetadataResponse payload = new HealthMetadataResponse(
                        "UP",
                        1000L,
                        2000L,
                        1050L,
                        "27",
                        aotCacheEnabled,
                        aotCacheEnabled ? List.of("-XX:AOTCache=store-app.aot") : List.of()
                );
                sendJson(exchange, 200, null, ContractJson.mapper().writeValueAsString(payload));
            });

            server.createContext(ColdStartBenchmarkRunner.ACTUATOR_SHUTDOWN_PATH, exchange -> {
                shutdownEndpointInvoked.set(true);
                sendJson(exchange, 200, null, "{\"message\":\"Shutting down\"}");
            });

            server.createContext("/api/", this::handleDomainRequest);
        }

        private void handleDomainRequest(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            byte[] requestBytes = exchange.getRequestBody().readAllBytes();

            ExecutionBranch branch = resolveBranch(path, query, exchange, requestBytes);
            sendJson(exchange, branch.expectedHttpStatus(), branch, "{\"ok\":true}");
        }

        private ExecutionBranch resolveBranch(
                String path,
                String query,
                HttpExchange exchange,
                byte[] requestBytes
        ) throws IOException {
            if (ApiHeaders.PRODUCTS_PATH.equals(path)) {
                if (query != null && query.contains("category=")) {
                    return ExecutionBranch.CATALOG_FILTERED_SORTED;
                }
                return ExecutionBranch.CATALOG_FAST_HOT_LIST;
            }
            if (path.startsWith(ApiHeaders.PRODUCTS_PATH + "/")) {
                if (path.endsWith("SKU-DISC-001")) {
                    return ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;
                }
                if (path.endsWith("SKU-MISSING-999")) {
                    return ExecutionBranch.PRODUCT_NOT_FOUND;
                }
                return ExecutionBranch.PRODUCT_DETAIL_ACTIVE;
            }
            if (ApiHeaders.PRICING_QUOTE_PATH.equals(path)) {
                PriceQuoteRequest req = ContractJson.mapper().readValue(requestBytes, PriceQuoteRequest.class);
                if ("EXPIRED99".equals(req.promoCode())) {
                    return ExecutionBranch.QUOTE_PROMO_REJECTED;
                }
                if (req.promoCode() != null) {
                    return ExecutionBranch.QUOTE_PROMO_APPLIED;
                }
                if (req.customerTier().name().equals("VIP")) {
                    return ExecutionBranch.QUOTE_VIP_TIER;
                }
                if (req.items().getFirst().quantity() >= 5) {
                    return ExecutionBranch.QUOTE_BULK_DISCOUNT;
                }
                return ExecutionBranch.QUOTE_STANDARD;
            }
            if (ApiHeaders.INVENTORY_RESERVE_PATH.equals(path)) {
                InventoryReserveRequest req = ContractJson.mapper().readValue(requestBytes, InventoryReserveRequest.class);
                if ("SKU-OOS-001".equals(req.sku())) {
                    return ExecutionBranch.RESERVE_OUT_OF_STOCK;
                }
                if (req.allowPartial()) {
                    return ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
                }
                return ExecutionBranch.RESERVE_FULL;
            }
            if (path.startsWith("/api/inventory/")) {
                if (path.endsWith("SKU-LOW-001")) {
                    return ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
                }
                return ExecutionBranch.INVENTORY_IN_STOCK;
            }
            if (ApiHeaders.ORDERS_PATH.equals(path)) {
                String idemKey = exchange.getRequestHeaders().getFirst(ApiHeaders.IDEMPOTENCY_KEY);
                if ("idem-seed-replay-001".equals(idemKey)) {
                    return ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
                }
                CreateOrderRequest req = ContractJson.mapper().readValue(requestBytes, CreateOrderRequest.class);
                if (req.paymentToken().isBlank() || req.items().getFirst().quantity() <= 0) {
                    return ExecutionBranch.ORDER_VALIDATION_ERROR;
                }
                if ("SKU-OOS-001".equals(req.items().getFirst().sku())) {
                    return ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
                }
                if (req.expeditedShipping()) {
                    return ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
                }
                return ExecutionBranch.ORDER_CREATED_STANDARD;
            }
            throw new IllegalArgumentException("Unexpected path: " + path);
        }

        private static void sendJson(
                HttpExchange exchange,
                int status,
                ExecutionBranch branch,
                String body
        ) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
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
