package com.example.aotcache.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.contract.ReservationStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@SuppressWarnings("NullAway.Init")
class StoreApiClientResultAndEndpointsTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-07-01T12:00:00Z");

    private final ObjectMapper mapper = ContractJson.mapper();
    private final Map<String, OrderResponse> persistedOrdersByIdemKey = new ConcurrentHashMap<>();
    private final Map<String, OrderResponse> persistedOrdersById = new ConcurrentHashMap<>();
    private HttpServer server;
    private StoreApiClient client;

    @BeforeEach
    void setUp() throws IOException {
        var seededReplayOrder = sampleOrderResponse(
                BranchScenarioTemplate.SEED_ORDER_ID,
                BranchScenarioTemplate.SEED_REPLAY_IDEMPOTENCY_KEY,
                true,
                "cust-ord-replay",
                CustomerTier.STANDARD,
                false
        );
        persistedOrdersByIdemKey.put(BranchScenarioTemplate.SEED_REPLAY_IDEMPOTENCY_KEY, seededReplayOrder);
        persistedOrdersById.put(BranchScenarioTemplate.SEED_ORDER_ID, seededReplayOrder);

        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext(ApiPaths.PRODUCTS, this::handleProducts);
        server.createContext(ApiPaths.PRICING_QUOTE, this::handlePricingQuote);
        server.createContext("/api/inventory", this::handleInventory);
        server.createContext(ApiPaths.ORDERS, this::handleOrders);

        server.createContext(ApiPaths.HEALTH, exchange -> {
            var health = new HealthMetadataResponse(
                    "UP",
                    1_780_000_000_000L,
                    98_765_432L,
                    1_780_000_000_120L,
                    "27",
                    "jdbc:h2:file:./build/data/store-db/retail",
                    "org.h2.Driver",
                    true,
                    List.of("-XX:AOTCache=store-app.aot")
            );
            respondJson(exchange, 200, null, health);
        });

        server.createContext(ApiPaths.ACTUATOR_SHUTDOWN, exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                respondJson(exchange, 405, null, Map.of("message", "Method Not Allowed"));
                return;
            }
            respondJson(exchange, 200, null, Map.of("message", "Shutting down, bye..."));
        });

        server.createContext("/api/slow", exchange -> {
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            respondJson(exchange, 200, null, Map.of("status", "delayed"));
        });

        server.start();
        client = StoreApiClient.forPort(server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void exercisesEveryTypedStoreEndpointWithHeadersStatusAndPositiveDurationNanos() {
        // 1. GET /api/products (hot list)
        var hotList = client.getProducts();
        assertThat(hotList.statusCode()).isEqualTo(200);
        assertThat(hotList.is2xxSuccessful()).isTrue();
        assertThat(hotList.is4xxClientError()).isFalse();
        assertThat(hotList.isError()).isFalse();
        assertThat(hotList.executionBranch()).contains(ExecutionBranch.CATALOG_FAST_HOT_LIST);
        assertThat(hotList.body()).isPresent();
        assertThat(hotList.body().orElseThrow().hotList()).isTrue();
        assertThat(hotList.errorBody()).isEmpty();
        assertThat(hotList.durationNanos()).isPositive();
        assertThat(hotList.duration()).isPositive();
        assertThat(hotList.durationMillis()).isPositive();

        // 2. GET /api/products (filtered & sorted)
        var filtered = client.getProducts(
                false,
                "ELECTRONICS",
                new BigDecimal("10.00"),
                new BigDecimal("500.00"),
                ProductSort.PRICE_ASC,
                0,
                10
        );
        assertThat(filtered.statusCode()).isEqualTo(200);
        assertThat(filtered.executionBranch()).contains(ExecutionBranch.CATALOG_FILTERED_SORTED);
        assertThat(filtered.body().orElseThrow().hotList()).isFalse();
        assertThat(filtered.body().orElseThrow().sort()).isEqualTo(ProductSort.PRICE_ASC);

        // 3. GET /api/products/{sku} (active & discontinued)
        var activeDetail = client.getProduct(BranchScenarioTemplate.SEED_ACTIVE_SKU);
        assertThat(activeDetail.statusCode()).isEqualTo(200);
        assertThat(activeDetail.executionBranch()).contains(ExecutionBranch.PRODUCT_DETAIL_ACTIVE);
        assertThat(activeDetail.body().orElseThrow().status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(activeDetail.durationNanos()).isPositive();

        var discontinuedDetail = client.getProduct(BranchScenarioTemplate.SEED_DISCONTINUED_SKU);
        assertThat(discontinuedDetail.statusCode()).isEqualTo(200);
        assertThat(discontinuedDetail.executionBranch()).contains(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED);
        assertThat(discontinuedDetail.body().orElseThrow().status()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinuedDetail.body().orElseThrow().replacementSkus())
                .containsExactly("SKU-HOT-001", "SKU-HOT-002");

        // 4. POST /api/pricing/quote (VIP & promo applied)
        var vipPriceQuote = client.quotePricing(new PriceQuoteRequest(
                "cust-vip-1",
                CustomerTier.VIP,
                null,
                List.of(new QuoteItemRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 2))
        ));
        assertThat(vipPriceQuote.statusCode()).isEqualTo(200);
        assertThat(vipPriceQuote.executionBranch()).contains(ExecutionBranch.QUOTE_VIP_TIER);
        assertThat(vipPriceQuote.body().orElseThrow().customerTier()).isEqualTo(CustomerTier.VIP);
        assertThat(vipPriceQuote.durationNanos()).isPositive();

        var promoQuote = client.quotePricing(new PriceQuoteRequest(
                "cust-promo-1",
                CustomerTier.STANDARD,
                BranchScenarioTemplate.SEED_VALID_PROMO_CODE,
                List.of(new QuoteItemRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 2))
        ));
        assertThat(promoQuote.statusCode()).isEqualTo(200);
        assertThat(promoQuote.executionBranch()).contains(ExecutionBranch.QUOTE_PROMO_APPLIED);
        assertThat(promoQuote.body().orElseThrow().appliedPromoCode())
                .isEqualTo(BranchScenarioTemplate.SEED_VALID_PROMO_CODE);

        // 5. GET /api/inventory/{sku} (in-stock & low-stock)
        var inStock = client.getInventory(BranchScenarioTemplate.SEED_ACTIVE_SKU);
        assertThat(inStock.statusCode()).isEqualTo(200);
        assertThat(inStock.executionBranch()).contains(ExecutionBranch.INVENTORY_IN_STOCK);
        assertThat(inStock.body().orElseThrow().lowStockAlert()).isFalse();
        assertThat(inStock.durationNanos()).isPositive();

        var lowStock = client.getInventory(BranchScenarioTemplate.SEED_LOW_STOCK_SKU);
        assertThat(lowStock.statusCode()).isEqualTo(200);
        assertThat(lowStock.executionBranch()).contains(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT);
        assertThat(lowStock.body().orElseThrow().lowStockAlert()).isTrue();

        // 6. POST /api/inventory/reserve (full & partial)
        var reserveFull = client.reserveStock(
                new InventoryReserveRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 2, false, "cust-r-1")
        );
        assertThat(reserveFull.statusCode()).isEqualTo(200);
        assertThat(reserveFull.executionBranch()).contains(ExecutionBranch.RESERVE_FULL);
        assertThat(reserveFull.body().orElseThrow().status()).isEqualTo(ReservationStatus.RESERVED_FULL);
        assertThat(reserveFull.durationNanos()).isPositive();

        var reservePartial = client.reserveStock(
                new InventoryReserveRequest(BranchScenarioTemplate.SEED_SCARCE_RESERVE_SKU, 50, true, "cust-r-2")
        );
        assertThat(reservePartial.statusCode()).isEqualTo(200);
        assertThat(reservePartial.executionBranch()).contains(ExecutionBranch.RESERVE_PARTIAL_ALLOWED);
        assertThat(reservePartial.body().orElseThrow().status()).isEqualTo(ReservationStatus.RESERVED_PARTIAL);

        // 7. POST /api/orders (without key, with key, idempotent replay, and VIP expedited)
        var stdOrderReq = new CreateOrderRequest(
                "cust-ord-1",
                CustomerTier.STANDARD,
                null,
                "tok_valid_01",
                false,
                List.of(new OrderItemRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 1))
        );
        var orderNoKey = client.submitOrder(stdOrderReq);
        assertThat(orderNoKey.statusCode()).isEqualTo(201);
        assertThat(orderNoKey.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_STANDARD);
        assertThat(orderNoKey.body().orElseThrow().idempotencyKey()).isNull();
        assertThat(orderNoKey.durationNanos()).isPositive();

        var orderWithKey = client.submitOrder(stdOrderReq, "idem-fresh-100");
        assertThat(orderWithKey.statusCode()).isEqualTo(201);
        assertThat(orderWithKey.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_STANDARD);
        assertThat(orderWithKey.body().orElseThrow().idempotencyKey()).isEqualTo("idem-fresh-100");

        var orderReplay = client.submitOrder(stdOrderReq, "idem-fresh-100");
        assertThat(orderReplay.statusCode()).isEqualTo(200);
        assertThat(orderReplay.executionBranch()).contains(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY);
        assertThat(orderReplay.body().orElseThrow().idempotentReplay()).isTrue();

        var vipCreateReq = new CreateOrderRequest(
                "cust-vip-9",
                CustomerTier.PLATINUM,
                null,
                "tok_valid_09",
                true,
                List.of(new OrderItemRequest(BranchScenarioTemplate.SEED_SECONDARY_ACTIVE_SKU, 1))
        );
        var vipOrder = client.submitOrder(vipCreateReq);
        assertThat(vipOrder.statusCode()).isEqualTo(201);
        assertThat(vipOrder.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP);
        assertThat(vipOrder.body().orElseThrow().expedited()).isTrue();

        // 8. GET /api/orders/{orderId}
        var createdOrderId = orderWithKey.body().orElseThrow().orderId();
        var fetchedOrder = client.getOrderById(createdOrderId);
        assertThat(fetchedOrder.statusCode()).isEqualTo(200);
        assertThat(fetchedOrder.executionBranch()).contains(ExecutionBranch.ORDER_FOUND);
        assertThat(fetchedOrder.body().orElseThrow().orderId()).isEqualTo(createdOrderId);
        assertThat(fetchedOrder.durationNanos()).isPositive();

        // 9. GET /api/health & POST /actuator/shutdown
        var health = client.checkHealth();
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.executionBranch()).isEmpty();
        assertThat(health.body().orElseThrow().status()).isEqualTo("UP");
        assertThat(health.body().orElseThrow().javaVersion()).isEqualTo("27");
        assertThat(health.durationNanos()).isPositive();

        var shutdownResult = client.shutdown();
        assertThat(shutdownResult.statusCode()).isEqualTo(200);
        assertThat(shutdownResult.executionBranch()).isEmpty();
        assertThat(shutdownResult.body().orElseThrow()).contains("Shutting down");
        assertThat(shutdownResult.durationNanos()).isPositive();
    }

    @Test
    void returnsErrorBodyAndExecutionBranchWithoutThrowingOnAll4xxDomainResponses() {
        // 400 Bad Request -> ORDER_VALIDATION_ERROR
        var badOrder = client.submitOrder(
                new CreateOrderRequest(
                        "",
                        CustomerTier.STANDARD,
                        null,
                        "",
                        false,
                        List.of(new OrderItemRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 0))
                ),
                "idem-invalid-400"
        );
        assertThat(badOrder.statusCode()).isEqualTo(400);
        assertThat(badOrder.is2xxSuccessful()).isFalse();
        assertThat(badOrder.is4xxClientError()).isTrue();
        assertThat(badOrder.isError()).isTrue();
        assertThat(badOrder.body()).isEmpty();
        assertThat(badOrder.executionBranch()).contains(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(badOrder.errorBody()).isPresent();
        assertThat(badOrder.errorBody().orElseThrow().errorCode()).isEqualTo("ORDER_VALIDATION_FAILED");
        assertThat(badOrder.errorBody().orElseThrow().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(badOrder.durationNanos()).isPositive();

        // 404 Not Found -> PRODUCT_NOT_FOUND & missing order lookup
        var missingProduct = client.getProduct(BranchScenarioTemplate.SEED_MISSING_SKU);
        assertThat(missingProduct.statusCode()).isEqualTo(404);
        assertThat(missingProduct.is4xxClientError()).isTrue();
        assertThat(missingProduct.body()).isEmpty();
        assertThat(missingProduct.executionBranch()).contains(ExecutionBranch.PRODUCT_NOT_FOUND);
        assertThat(missingProduct.errorBody().orElseThrow().errorCode()).isEqualTo("PRODUCT_NOT_FOUND");
        assertThat(missingProduct.durationNanos()).isPositive();

        var missingOrder = client.getOrderById(BranchScenarioTemplate.SEED_MISSING_ORDER_ID);
        assertThat(missingOrder.statusCode()).isEqualTo(404);
        assertThat(missingOrder.is4xxClientError()).isTrue();
        assertThat(missingOrder.body()).isEmpty();
        assertThat(missingOrder.executionBranch()).contains(ExecutionBranch.ORDER_NOT_FOUND);
        assertThat(missingOrder.errorBody().orElseThrow().errorCode()).isEqualTo("ORDER_NOT_FOUND");
        assertThat(missingOrder.durationNanos()).isPositive();

        // 409 Conflict -> RESERVE_OUT_OF_STOCK & ORDER_REJECTED_INSUFFICIENT_STOCK
        var oosReserve = client.reserveStock(
                new InventoryReserveRequest(BranchScenarioTemplate.SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-1")
        );
        assertThat(oosReserve.statusCode()).isEqualTo(409);
        assertThat(oosReserve.is4xxClientError()).isTrue();
        assertThat(oosReserve.body()).isEmpty();
        assertThat(oosReserve.executionBranch()).contains(ExecutionBranch.RESERVE_OUT_OF_STOCK);
        assertThat(oosReserve.errorBody().orElseThrow().errorCode()).isEqualTo("OUT_OF_STOCK");
        assertThat(oosReserve.durationNanos()).isPositive();

        var oosOrder = client.submitOrder(
                new CreateOrderRequest(
                        "cust-oos-order",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_1",
                        false,
                        List.of(new OrderItemRequest(BranchScenarioTemplate.SEED_OUT_OF_STOCK_SKU, 5))
                ),
                "idem-oos-409"
        );
        assertThat(oosOrder.statusCode()).isEqualTo(409);
        assertThat(oosOrder.is4xxClientError()).isTrue();
        assertThat(oosOrder.body()).isEmpty();
        assertThat(oosOrder.executionBranch()).contains(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK);
        assertThat(oosOrder.errorBody().orElseThrow().errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(oosOrder.durationNanos()).isPositive();

        // 422 Unprocessable Entity -> QUOTE_PROMO_REJECTED
        var rejectedPromo = client.quotePricing(new PriceQuoteRequest(
                "cust-promo-422",
                CustomerTier.STANDARD,
                BranchScenarioTemplate.SEED_EXPIRED_PROMO_CODE,
                List.of(new QuoteItemRequest(BranchScenarioTemplate.SEED_ACTIVE_SKU, 1))
        ));
        assertThat(rejectedPromo.statusCode()).isEqualTo(422);
        assertThat(rejectedPromo.is4xxClientError()).isTrue();
        assertThat(rejectedPromo.body()).isEmpty();
        assertThat(rejectedPromo.executionBranch()).contains(ExecutionBranch.QUOTE_PROMO_REJECTED);
        assertThat(rejectedPromo.errorBody().orElseThrow().errorCode()).isEqualTo("PROMO_REJECTED");
        assertThat(rejectedPromo.durationNanos()).isPositive();
    }

    @ParameterizedTest
    @EnumSource(ExecutionBranch.class)
    void executesAllBranchScenarioTemplatesWithExpectedStatusTypedBodyAndBranchHeader(
            ExecutionBranch branch
    ) {
        var template = BranchDistributionSpec.templateFor(branch, 3);
        var typedResult = client.executeScenario(template);
        assertThat(typedResult.statusCode()).isEqualTo(branch.expectedHttpStatus());
        assertThat(typedResult.executionBranch()).contains(branch);
        assertThat(typedResult.durationNanos()).isPositive();

        if (branch.isSuccessStatus()) {
            assertThat(typedResult.body()).isPresent();
            assertThat(typedResult.errorBody()).isEmpty();
        } else {
            assertThat(typedResult.body()).isEmpty();
            assertThat(typedResult.errorBody()).isPresent();
            assertThat(typedResult.errorBody().orElseThrow().branch()).isEqualTo(branch);
        }

        var rawResult = client.executeScenarioRaw(BranchScenarioTemplate.forBranch(branch, 9));
        assertThat(rawResult.statusCode()).isEqualTo(branch.expectedHttpStatus());
        assertThat(rawResult.executionBranch()).contains(branch);
        assertThat(rawResult.durationNanos()).isPositive();
    }

    @Test
    void executesSampledScenarioSequenceDeterministically() {
        var sampledSequence = BranchDistributionSpec.sampleScenarioSequence(30, 0xBEEFL);
        for (var step : sampledSequence) {
            var result = client.executeScenario(step);
            assertThat(result.statusCode()).isEqualTo(step.expectedHttpStatus());
            assertThat(result.executionBranch()).contains(step.branch());
            assertThat(result.durationNanos()).isPositive();
        }
    }

    @Test
    void supportsCustomizableBuilderTimeoutsAndAutoCloseableLifecycle() {
        var port = server.getAddress().getPort();

        // 1. Custom fast request timeout triggers UncheckedIOException wrapping HttpTimeoutException on slow endpoint
        try (var fastTimeoutClient = StoreApiClient.builderForPort(port)
                .connectTimeout(Duration.ofMillis(500))
                .requestTimeout(Duration.ofMillis(75))
                .build()) {
            assertThat(fastTimeoutClient.connectTimeout()).isEqualTo(Duration.ofMillis(500));
            assertThat(fastTimeoutClient.requestTimeout()).isEqualTo(Duration.ofMillis(75));
            assertThat(fastTimeoutClient.isClosed()).isFalse();

            var slowReq = fastTimeoutClient.buildRequest("GET", "/api/slow", Map.of(), null);
            assertThatThrownBy(() -> fastTimeoutClient.sendRawForResult(slowReq))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasCauseInstanceOf(HttpTimeoutException.class);
        }

        // 2. Calling a closed client fails deterministically with IllegalStateException
        var ownedClient = StoreApiClient.forPort(port, Duration.ofSeconds(2), Duration.ofSeconds(2));
        assertThat(ownedClient.checkHealth().statusCode()).isEqualTo(200);
        ownedClient.close();
        ownedClient.close(); // idempotent close
        assertThat(ownedClient.isClosed()).isTrue();
        assertThatThrownBy(ownedClient::checkHealth)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already closed");

        // 3. Externally supplied HttpClient is not closed by default when wrapper closes
        try (var sharedHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build()) {
            var borrowedWrapper = StoreApiClient.builder(URI.create("http://127.0.0.1:" + port))
                    .httpClient(sharedHttpClient)
                    .objectMapper(mapper)
                    .requestTimeout(Duration.ofSeconds(3))
                    .build();
            assertThat(borrowedWrapper.checkHealth().statusCode()).isEqualTo(200);
            borrowedWrapper.close();
            assertThat(borrowedWrapper.isClosed()).isTrue();

            // Shared HttpClient remains usable by a second StoreApiClient
            try (var secondWrapper = new StoreApiClient(
                    URI.create("http://127.0.0.1:" + port),
                    sharedHttpClient,
                    mapper,
                    Duration.ofSeconds(3)
            )) {
                assertThat(secondWrapper.checkHealth().statusCode()).isEqualTo(200);
            }
        }

        // 4. Rejects non-positive timeouts and non-positive ApiCallResult durationNanos
        assertThatThrownBy(() -> StoreApiClient.builderForPort(port).connectTimeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreApiClient.builderForPort(port).requestTimeout(Duration.ofMillis(-5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ApiCallResult<>(
                200,
                Optional.of("ok"),
                Optional.empty(),
                Optional.empty(),
                HttpHeaders.of(Map.of(), (k, v) -> true),
                "ok",
                0L
        )).isInstanceOf(IllegalArgumentException.class);
    }

    // -------------------------------------------------------------------------
    // Ephemeral HttpServer Stub Handlers Covering All 20 Branches + Lookups
    // -------------------------------------------------------------------------

    private void handleProducts(HttpExchange exchange) throws IOException {
        var path = exchange.getRequestURI().getRawPath();
        if (ApiPaths.PRODUCTS.equals(path)) {
            var query = exchange.getRequestURI().getRawQuery();
            var filtered = query != null && (query.contains("category=")
                    || query.contains("minPrice=")
                    || query.contains("maxPrice=")
                    || query.contains("sort="));
            var branch = filtered
                    ? ExecutionBranch.CATALOG_FILTERED_SORTED
                    : ExecutionBranch.CATALOG_FAST_HOT_LIST;
            var response = new CatalogPageResponse(
                    List.of(new ProductSummaryResponse(
                            BranchScenarioTemplate.SEED_ACTIVE_SKU,
                            "Pro Wireless Mouse",
                            "ELECTRONICS",
                            new BigDecimal("79.99"),
                            ProductStatus.ACTIVE,
                            true,
                            95,
                            450
                    )),
                    1L,
                    filtered ? "ELECTRONICS" : null,
                    filtered ? new BigDecimal("10.00") : null,
                    filtered ? new BigDecimal("500.00") : null,
                    filtered ? ProductSort.PRICE_ASC : ProductSort.POPULARITY,
                    !filtered
            );
            respondJson(exchange, 200, branch, response);
            return;
        }

        var sku = decodeTail(path, ApiPaths.PRODUCTS + "/");
        if (sku.startsWith("SKU-MISSING")) {
            respondError(exchange, 404, ExecutionBranch.PRODUCT_NOT_FOUND, "PRODUCT_NOT_FOUND", "Unknown SKU: " + sku);
        } else if (sku.startsWith("SKU-DISC")) {
            var detail = new ProductDetailResponse(
                    sku,
                    "Legacy Dock",
                    "Discontinued generation dock",
                    "ELECTRONICS",
                    new BigDecimal("89.99"),
                    ProductStatus.DISCONTINUED,
                    false,
                    30,
                    0,
                    false,
                    List.of("SKU-HOT-001", "SKU-HOT-002")
            );
            respondJson(exchange, 200, ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, detail);
        } else {
            var detail = new ProductDetailResponse(
                    sku,
                    "Active Retail Product",
                    "In-stock active item",
                    "ELECTRONICS",
                    new BigDecimal("129.99"),
                    ProductStatus.ACTIVE,
                    true,
                    90,
                    500,
                    false,
                    List.of()
            );
            respondJson(exchange, 200, ExecutionBranch.PRODUCT_DETAIL_ACTIVE, detail);
        }
    }

    private void handlePricingQuote(HttpExchange exchange) throws IOException {
        var bodyBytes = exchange.getRequestBody().readAllBytes();
        var req = mapper.readValue(bodyBytes, PriceQuoteRequest.class);
        var promo = req.promoCode();

        if (promo != null && !promo.isBlank()) {
            if (promo.startsWith("EXPIRED")
                    || promo.startsWith("INVALID")
                    || promo.startsWith("MINSPEND")) {
                respondError(
                        exchange,
                        422,
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        "PROMO_REJECTED",
                        "Rejected promo code: " + promo
                );
                return;
            }
            respondQuote(exchange, req, ExecutionBranch.QUOTE_PROMO_APPLIED, promo);
            return;
        }

        var tier = Objects.requireNonNullElse(req.customerTier(), CustomerTier.STANDARD);
        var hasBulk = req.items().stream().anyMatch(item -> item.quantity() >= 5);
        if (hasBulk && tier == CustomerTier.STANDARD) {
            respondQuote(exchange, req, ExecutionBranch.QUOTE_BULK_DISCOUNT, null);
            return;
        }

        if (tier.isVipOrHigher()) {
            respondQuote(exchange, req, ExecutionBranch.QUOTE_VIP_TIER, null);
            return;
        }

        respondQuote(exchange, req, ExecutionBranch.QUOTE_STANDARD, null);
    }

    private void respondQuote(
            HttpExchange exchange,
            PriceQuoteRequest req,
            ExecutionBranch branch,
            @Nullable String appliedPromo
    ) throws IOException {
        var payload = new PriceQuoteResponse(
                req.customerId(),
                Objects.requireNonNullElse(req.customerTier(), CustomerTier.STANDARD),
                appliedPromo,
                branch,
                List.of(new QuoteLineBreakdown(
                        Objects.requireNonNullElse(req.items().getFirst().sku(), ""),
                        "Quoted Item",
                        req.items().getFirst().quantity(),
                        new BigDecimal("50.00"),
                        new BigDecimal("100.00"),
                        BigDecimal.ZERO,
                        new BigDecimal("100.00")
                )),
                new BigDecimal("100.00"),
                branch == ExecutionBranch.QUOTE_VIP_TIER ? new BigDecimal("10.00") : BigDecimal.ZERO,
                appliedPromo != null ? new BigDecimal("10.00") : BigDecimal.ZERO,
                branch == ExecutionBranch.QUOTE_BULK_DISCOUNT ? new BigDecimal("8.00") : BigDecimal.ZERO,
                new BigDecimal("5.99"),
                new BigDecimal("7.50"),
                new BigDecimal("103.49"),
                "USD",
                FIXED_INSTANT
        );
        respondJson(exchange, 200, branch, payload);
    }

    private void handleInventory(HttpExchange exchange) throws IOException {
        var path = exchange.getRequestURI().getRawPath();
        if (ApiPaths.INVENTORY_RESERVE.equals(path)) {
            var req = mapper.readValue(
                    exchange.getRequestBody().readAllBytes(),
                    InventoryReserveRequest.class
            );
            var reqSku = Objects.requireNonNullElse(req.sku(), "");
            if (reqSku.startsWith("SKU-OOS") || (!req.allowPartial() && req.requestedQuantity() > 1_000)) {
                respondError(
                        exchange,
                        409,
                        ExecutionBranch.RESERVE_OUT_OF_STOCK,
                        "OUT_OF_STOCK",
                        "Insufficient stock for " + reqSku
                );
                return;
            }
            if (req.allowPartial() && (isLowOrScarceSku(reqSku) || req.requestedQuantity() >= 50)) {
                var partial = new InventoryReserveResponse(
                        "res-partial-1",
                        reqSku,
                        req.requestedQuantity(),
                        2,
                        0,
                        ReservationStatus.RESERVED_PARTIAL,
                        FIXED_INSTANT.plusSeconds(600)
                );
                respondJson(exchange, 200, ExecutionBranch.RESERVE_PARTIAL_ALLOWED, partial);
                return;
            }
            var full = new InventoryReserveResponse(
                    "res-full-1",
                    reqSku,
                    req.requestedQuantity(),
                    req.requestedQuantity(),
                    500,
                    ReservationStatus.RESERVED_FULL,
                    FIXED_INSTANT.plusSeconds(600)
            );
            respondJson(exchange, 200, ExecutionBranch.RESERVE_FULL, full);
            return;
        }

        var sku = decodeTail(path, "/api/inventory/");
        var lowStock = isLowOrScarceSku(sku);
        var branch = lowStock
                ? ExecutionBranch.INVENTORY_LOW_STOCK_ALERT
                : ExecutionBranch.INVENTORY_IN_STOCK;
        var status = new InventoryStatusResponse(
                sku,
                lowStock ? 3 : 800,
                1,
                10,
                lowStock,
                FIXED_INSTANT
        );
        respondJson(exchange, 200, branch, status);
    }

    private void handleOrders(HttpExchange exchange) throws IOException {
        var path = exchange.getRequestURI().getRawPath();
        if ("GET".equals(exchange.getRequestMethod()) && path.startsWith(ApiPaths.ORDERS + "/")) {
            var orderId = decodeTail(path, ApiPaths.ORDERS + "/");
            var found = persistedOrdersById.get(orderId);
            if (found == null) {
                respondError(exchange, 404, ExecutionBranch.ORDER_NOT_FOUND, "ORDER_NOT_FOUND", "Order not found: " + orderId);
            } else {
                respondJson(exchange, 200, ExecutionBranch.ORDER_FOUND, found);
            }
            return;
        }

        var idemKey = exchange.getRequestHeaders().getFirst(ApiHeaders.IDEMPOTENCY_KEY);
        var req = mapper.readValue(
                exchange.getRequestBody().readAllBytes(),
                CreateOrderRequest.class
        );

        if (idemKey != null && !idemKey.isBlank()) {
            var existing = persistedOrdersByIdemKey.get(idemKey);
            if (existing != null) {
                var replayed = sampleOrderResponse(
                        existing.orderId(),
                        idemKey,
                        true,
                        existing.customerId(),
                        existing.customerTier(),
                        existing.expedited()
                );
                respondJson(exchange, 200, ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, replayed);
                return;
            }
        }

        var customerId = req.customerId();
        var paymentToken = req.paymentToken();
        var invalid = customerId == null
                || customerId.isBlank()
                || paymentToken == null
                || paymentToken.isBlank()
                || req.items().isEmpty()
                || req.items().stream().anyMatch(i -> {
                    var sku = i.sku();
                    return i.quantity() <= 0 || sku == null || sku.isBlank();
                });
        if (invalid || customerId == null) {
            respondError(
                    exchange,
                    400,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "ORDER_VALIDATION_FAILED",
                    "Invalid order request payload"
            );
            return;
        }

        var insufficientStock = req.items().stream()
                .anyMatch(item -> Objects.requireNonNullElse(item.sku(), "").startsWith("SKU-OOS")
                        || item.quantity() >= 1_000);
        if (insufficientStock) {
            respondError(
                    exchange,
                    409,
                    ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                    "INSUFFICIENT_STOCK",
                    "Insufficient stock to fulfill order"
            );
            return;
        }

        var tier = Objects.requireNonNullElse(req.customerTier(), CustomerTier.STANDARD);
        var branch = (req.expeditedShipping() && tier.isVipOrHigher())
                ? ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP
                : ExecutionBranch.ORDER_CREATED_STANDARD;

        var orderId = "ORD-" + (10_000 + persistedOrdersById.size() + 1);
        var created = sampleOrderResponse(
                orderId,
                (idemKey == null || idemKey.isBlank()) ? null : idemKey,
                false,
                customerId,
                tier,
                req.expeditedShipping()
        );
        persistedOrdersById.put(orderId, created);
        if (idemKey != null && !idemKey.isBlank()) {
            persistedOrdersByIdemKey.put(idemKey, created);
        }
        respondJson(exchange, 201, branch, created);
    }

    private static OrderResponse sampleOrderResponse(
            String orderId,
            @Nullable String idempotencyKey,
            boolean replay,
            String customerId,
            CustomerTier tier,
            boolean expedited
    ) {
        return new OrderResponse(
                orderId,
                idempotencyKey,
                replay,
                customerId,
                tier,
                OrderStatus.CONFIRMED,
                expedited,
                expedited ? 50 : 10,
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
    }

    private static boolean isLowOrScarceSku(String sku) {
        return sku.startsWith("SKU-LOW") || sku.startsWith("SKU-SCARCE");
    }

    private static String decodeTail(String rawPath, String prefix) {
        return URLDecoder.decode(rawPath.substring(prefix.length()), StandardCharsets.UTF_8);
    }

    private void respondError(
            HttpExchange exchange,
            int status,
            @Nullable ExecutionBranch branch,
            String errorCode,
            String message
    ) throws IOException {
        var error = new ApiErrorResponse(
                errorCode,
                message,
                status,
                exchange.getRequestURI().getPath(),
                branch,
                FIXED_INSTANT,
                Map.of("code", errorCode)
        );
        respondJson(exchange, status, branch, error);
    }

    private void respondJson(
            HttpExchange exchange,
            int status,
            @Nullable ExecutionBranch branch,
            Object payload
    ) throws IOException {
        var bytes = mapper.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (branch != null) {
            exchange.getResponseHeaders().set(ApiHeaders.EXECUTION_BRANCH, branch.headerValue());
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (var os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
