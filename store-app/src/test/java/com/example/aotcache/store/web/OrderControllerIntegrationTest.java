package com.example.aotcache.store.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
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
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.OrderTotals;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:orders_controller_test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
            "spring.datasource.driver-class-name=org.h2.Driver",
            "spring.datasource.username=sa",
            "spring.datasource.password=",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
class OrderControllerIntegrationTest {

    // Canonical BranchScenarioTemplate fixture identifiers verified without depending on :store-db-setup
    private static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    private static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    private static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    private static final String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    private static final String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    private static final String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";
    private static final String SEED_VALID_PROMO_CODE = "FLASH10";
    private static final String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";
    private static final String SEED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-001";
    private static final String SEED_ORDER_ID = "ord-seed-001";
    private static final String SEED_MISSING_ORDER_ID = "ord-missing-999";

    private static final Instant SEED_NOW = Instant.parse("2025-01-15T12:00:00Z");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @BeforeEach
    void resetAndSeedInMemoryFixtures() {
        orderRepository.deleteAll();
        inventoryRepository.deleteAll();
        promoCodeRepository.deleteAll();
        productRepository.deleteAll();
        orderRepository.flush();

        List<ProductEntity> products = List.of(
                activeProduct(SEED_ACTIVE_SKU, "Apex Noise-Canceling Headphones #1", "ELECTRONICS", "79.99", 980, true),
                activeProduct(SEED_SECONDARY_ACTIVE_SKU, "Nova 4K Monitor #2", "ELECTRONICS", "129.99", 950, true),
                activeProduct("SKU-0226", "Precision Wireless Keyboard", "GAMING", "89.50", 820, false),
                activeProduct("SKU-0227", "Titanium Standing Desk", "HOME_OFFICE", "249.00", 810, false),
                activeProduct("SKU-0228", "Insulated Trail Bottle", "OUTDOORS", "34.99", 740, false),
                activeProduct("SKU-0229", "Braided Thunderbolt Cable", "ACCESSORIES", "29.99", 730, false),
                activeProduct(SEED_LOW_STOCK_SKU, "Limited Flash-Sale Hoodie", "APPAREL", "64.00", 790, false),
                activeProduct(SEED_SCARCE_RESERVE_SKU, "Collector Mechanical Keycap Set", "GAMING", "45.00", 770, false),
                activeProduct(SEED_OUT_OF_STOCK_SKU, "Sold-Out Smart Speaker", "ELECTRONICS", "99.00", 760, false),
                new ProductEntity(
                        UUID.randomUUID().toString(),
                        SEED_DISCONTINUED_SKU,
                        "Legacy USB-C Dock Gen1",
                        "ELECTRONICS",
                        "Discontinued first-generation dock",
                        new BigDecimal("119.99"),
                        new BigDecimal("0.450"),
                        300,
                        false,
                        ProductStatus.DISCONTINUED,
                        List.of(SEED_ACTIVE_SKU, SEED_SECONDARY_ACTIVE_SKU),
                        SEED_NOW));
        productRepository.saveAllAndFlush(products);

        List<InventoryItemEntity> inventory = List.of(
                inventoryItem(SEED_ACTIVE_SKU, 100_000, 10),
                inventoryItem(SEED_SECONDARY_ACTIVE_SKU, 100_000, 10),
                inventoryItem("SKU-0226", 500, 10),
                inventoryItem("SKU-0227", 500, 10),
                inventoryItem("SKU-0228", 500, 10),
                inventoryItem("SKU-0229", 500, 10),
                inventoryItem(SEED_LOW_STOCK_SKU, 3, 10),
                inventoryItem(SEED_SCARCE_RESERVE_SKU, 25, 30),
                inventoryItem(SEED_OUT_OF_STOCK_SKU, 0, 10));
        inventoryRepository.saveAllAndFlush(inventory);

        List<PromoCodeEntity> promos = List.of(
                new PromoCodeEntity(
                        UUID.randomUUID().toString(),
                        SEED_VALID_PROMO_CODE,
                        "10% flash-sale discount on orders >= $50",
                        new BigDecimal("10.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("50.00"),
                        true,
                        Instant.parse("2024-01-01T00:00:00Z"),
                        Instant.parse("2035-12-31T23:59:59Z"),
                        null,
                        0),
                new PromoCodeEntity(
                        UUID.randomUUID().toString(),
                        SEED_EXPIRED_PROMO_CODE,
                        "Expired promo code fixture",
                        new BigDecimal("15.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("25.00"),
                        true,
                        Instant.parse("2023-01-01T00:00:00Z"),
                        Instant.parse("2023-12-31T23:59:59Z"),
                        100,
                        5));
        promoCodeRepository.saveAllAndFlush(promos);

        List<OrderEntity> seedOrders = new ArrayList<>();
        seedOrders.add(buildCanonicalReplaySeedOrder());
        for (int i = 2; i <= 5; i++) {
            seedOrders.add(buildMultiLineSeedOrder(String.format("ord-seed-%03d", i), i % 2 == 0));
        }
        orderRepository.saveAllAndFlush(seedOrders);
    }

    @Test
    void postOrdersStandardAndExpeditedVipPersistOrdersDeductInventoryAndSupportGetLookup() {
        String stdSku = "SKU-0226";
        InventoryItemEntity beforeStdInv = inventoryRepository.findBySku(stdSku).orElseThrow();
        int initialStdAvailable = beforeStdInv.getAvailableQuantity();
        ProductEntity stdProduct = productRepository.findBySku(stdSku).orElseThrow();

        CreateOrderRequest stdRequest = new CreateOrderRequest(
                "cust-ord-std-1",
                CustomerTier.STANDARD,
                null,
                "tok_live_valid_std_001",
                false,
                List.of(new OrderItemRequest(stdSku, 2)));

        ResponseEntity<OrderResponse> stdResponse =
                postOrder(stdRequest, "idem-int-std-001", OrderResponse.class);

        assertThat(stdResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(stdResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_STANDARD.headerValue());

        OrderResponse stdBody = stdResponse.getBody();
        assertThat(stdBody).isNotNull();
        assertThat(stdBody.orderId()).startsWith("ORD-");
        assertThat(stdBody.idempotencyKey()).isEqualTo("idem-int-std-001");
        assertThat(stdBody.idempotentReplay()).isFalse();
        assertThat(stdBody.status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(stdBody.expedited()).isFalse();
        assertThat(stdBody.lines()).hasSize(1);

        BigDecimal expectedStdSubtotal = stdProduct.getUnitPrice()
                .multiply(BigDecimal.valueOf(2))
                .setScale(2, RoundingMode.HALF_UP);
        assertThat(stdBody.subtotal()).isEqualByComparingTo(expectedStdSubtotal);

        InventoryItemEntity afterStdInv = inventoryRepository.findBySku(stdSku).orElseThrow();
        assertThat(afterStdInv.getAvailableQuantity()).isEqualTo(initialStdAvailable - 2);

        // GET /api/orders/{orderId} -> 200 OK found
        ResponseEntity<OrderResponse> fetchedStd =
                restTemplate.getForEntity(ApiPaths.orderById(stdBody.orderId()), OrderResponse.class);
        assertThat(fetchedStd.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetchedStd.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_STANDARD.headerValue());
        assertThat(fetchedStd.getBody()).isNotNull();
        assertThat(fetchedStd.getBody().orderId()).isEqualTo(stdBody.orderId());
        assertThat(fetchedStd.getBody().grandTotal()).isEqualByComparingTo(stdBody.grandTotal());
        assertThat(fetchedStd.getBody().lines()).hasSize(1);

        // Expedited VIP order -> 201 Created with ORDER_CREATED_EXPEDITED_VIP and loyalty points
        String vipSku = "SKU-0227";
        int initialVipAvailable = inventoryRepository.findBySku(vipSku).orElseThrow().getAvailableQuantity();
        CreateOrderRequest vipRequest = new CreateOrderRequest(
                "cust-ord-vip-1",
                CustomerTier.VIP,
                SEED_VALID_PROMO_CODE,
                "tok_valid_vip_0",
                true,
                List.of(new OrderItemRequest(vipSku, 3)));

        ResponseEntity<OrderResponse> vipResponse =
                postOrder(vipRequest, "idem-int-vip-001", OrderResponse.class);

        assertThat(vipResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(vipResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP.headerValue());

        OrderResponse vipBody = vipResponse.getBody();
        assertThat(vipBody).isNotNull();
        assertThat(vipBody.status()).isEqualTo(OrderStatus.EXPEDITED_VIP);
        assertThat(vipBody.expedited()).isTrue();
        assertThat(vipBody.shippingFee()).isEqualByComparingTo("0.00");
        assertThat(vipBody.discountTotal()).isPositive();
        assertThat(vipBody.loyaltyPointsEarned()).isPositive();
        assertThat(inventoryRepository.findBySku(vipSku).orElseThrow().getAvailableQuantity())
                .isEqualTo(initialVipAvailable - 3);

        // GET /api/orders/{orderId} on expedited order and seeded orders
        ResponseEntity<OrderResponse> fetchedVip =
                restTemplate.getForEntity(ApiPaths.orderById(vipBody.orderId()), OrderResponse.class);
        assertThat(fetchedVip.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetchedVip.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP.headerValue());

        ResponseEntity<OrderResponse> seedOrderOneResp =
                restTemplate.getForEntity(ApiPaths.orderById(SEED_ORDER_ID), OrderResponse.class);
        assertThat(seedOrderOneResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(seedOrderOneResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_STANDARD.headerValue());
        assertThat(seedOrderOneResp.getBody()).isNotNull();
        assertThat(seedOrderOneResp.getBody().orderId()).isEqualTo(SEED_ORDER_ID);
        assertThat(seedOrderOneResp.getBody().lines()).hasSize(1);

        for (int i = 2; i <= 5; i++) {
            String seedOrderId = String.format("ord-seed-%03d", i);
            ResponseEntity<OrderResponse> seededResp =
                    restTemplate.getForEntity(ApiPaths.orderById(seedOrderId), OrderResponse.class);
            assertThat(seededResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(seededResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH)).isNotBlank();
            assertThat(seededResp.getBody()).isNotNull();
            assertThat(seededResp.getBody().orderId()).isEqualTo(seedOrderId);
            assertThat(seededResp.getBody().lines()).hasSize(2);
        }

        // GET /api/orders/{orderId} -> 404 Not Found
        ResponseEntity<ApiErrorResponse> missingResp = restTemplate.getForEntity(
                ApiPaths.orderById(SEED_MISSING_ORDER_ID), ApiErrorResponse.class);
        assertThat(missingResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR.headerValue());
        assertThat(missingResp.getBody()).isNotNull();
        assertThat(missingResp.getBody().status()).isEqualTo(404);
        assertThat(missingResp.getBody().errorCode()).isEqualTo("ORDER_NOT_FOUND");
        assertThat(missingResp.getBody().details())
                .containsEntry("orderId", SEED_MISSING_ORDER_ID);
    }

    @Test
    void repeatingIdempotencyKeyReturns200ReplayWithoutDoubleDeductingStock() {
        String sku = "SKU-0228";
        int stockBeforeFirst = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        long orderCountBeforeFirst = orderRepository.count();

        CreateOrderRequest request = new CreateOrderRequest(
                "cust-replay-test",
                CustomerTier.STANDARD,
                null,
                "tok_live_replay_777",
                false,
                List.of(new OrderItemRequest(sku, 4)));

        // First call -> 201 Created (ORDER_CREATED_STANDARD)
        ResponseEntity<OrderResponse> initialResp =
                postOrder(request, "idem-dedup-key-777", OrderResponse.class);
        assertThat(initialResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(initialResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_CREATED_STANDARD.headerValue());
        assertThat(initialResp.getBody()).isNotNull();
        assertThat(initialResp.getBody().idempotentReplay()).isFalse();

        int stockAfterFirst = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        assertThat(stockAfterFirst).isEqualTo(stockBeforeFirst - 4);
        assertThat(orderRepository.count()).isEqualTo(orderCountBeforeFirst + 1);

        // Second call with identical Idempotency-Key -> 200 OK (ORDER_IDEMPOTENT_REPLAY)
        ResponseEntity<OrderResponse> replayResp =
                postOrder(request, "idem-dedup-key-777", OrderResponse.class);
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replayResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY.headerValue());
        assertThat(replayResp.getBody()).isNotNull();
        assertThat(replayResp.getBody().orderId()).isEqualTo(initialResp.getBody().orderId());
        assertThat(replayResp.getBody().idempotentReplay()).isTrue();
        assertThat(replayResp.getBody().grandTotal()).isEqualByComparingTo(initialResp.getBody().grandTotal());

        // Verify inventory was NOT double-deducted and no extra order row was inserted
        int stockAfterReplay = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        assertThat(stockAfterReplay).isEqualTo(stockAfterFirst);
        assertThat(orderRepository.count()).isEqualTo(orderCountBeforeFirst + 1);

        // Also verify pre-seeded canonical replay key (SEED_REPLAY_IDEMPOTENCY_KEY)
        int seedActiveStockBefore = inventoryRepository.findBySku(SEED_ACTIVE_SKU)
                .orElseThrow()
                .getAvailableQuantity();
        ResponseEntity<OrderResponse> seededReplayResp = postOrder(
                new CreateOrderRequest(
                        "cust-ord-replay",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_replay_001",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                SEED_REPLAY_IDEMPOTENCY_KEY,
                OrderResponse.class);
        assertThat(seededReplayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(seededReplayResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY.headerValue());
        assertThat(seededReplayResp.getBody()).isNotNull();
        assertThat(seededReplayResp.getBody().orderId()).isEqualTo(SEED_ORDER_ID);
        assertThat(seededReplayResp.getBody().idempotentReplay()).isTrue();
        assertThat(inventoryRepository.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                .isEqualTo(seedActiveStockBefore);
    }

    @Test
    void multiItemOrderInsufficientStockReturns409AndRollsBackEarlierItemStockDeductions() {
        String stockedFirstSku = "SKU-0229";
        String exhaustedSecondSku = SEED_OUT_OF_STOCK_SKU;

        InventoryItemEntity firstBefore = inventoryRepository.findBySku(stockedFirstSku).orElseThrow();
        int initialFirstAvailable = firstBefore.getAvailableQuantity();
        Long initialFirstVersion = firstBefore.getVersion();
        assertThat(initialFirstAvailable).isGreaterThanOrEqualTo(100);
        assertThat(inventoryRepository.findBySku(exhaustedSecondSku).orElseThrow().getAvailableQuantity())
                .isZero();

        long orderCountBefore = orderRepository.count();

        CreateOrderRequest multiItemFailRequest = new CreateOrderRequest(
                "cust-rollback-test",
                CustomerTier.STANDARD,
                null,
                "tok_live_rollback_1",
                false,
                List.of(
                        new OrderItemRequest(stockedFirstSku, 7),
                        new OrderItemRequest(exhaustedSecondSku, 1)));

        ResponseEntity<ApiErrorResponse> conflictResp =
                postOrder(multiItemFailRequest, "idem-rollback-attempt-1", ApiErrorResponse.class);

        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK.headerValue());
        assertThat(conflictResp.getBody()).isNotNull();
        assertThat(conflictResp.getBody().errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(conflictResp.getBody().branch()).isEqualTo(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK);
        assertThat(conflictResp.getBody().details()).containsEntry("sku", exhaustedSecondSku);

        // Assert transaction rolled back: earlier item stock & version untouched, and no order/idempotency record saved
        InventoryItemEntity firstAfter = inventoryRepository.findBySku(stockedFirstSku).orElseThrow();
        assertThat(firstAfter.getAvailableQuantity())
                .as("Earlier item stock deduction must be rolled back when subsequent item fails stock check")
                .isEqualTo(initialFirstAvailable);
        assertThat(firstAfter.getVersion()).isEqualTo(initialFirstVersion);
        assertThat(orderRepository.count()).isEqualTo(orderCountBefore);
        assertThat(orderRepository.findByIdempotencyKey("idem-rollback-attempt-1")).isEmpty();
    }

    @Test
    void postOrdersValidationErrorsViaBeanValidationMalformedJsonAndServiceInvariantsEmit400AndBranchHeader() {
        // 1. Spring @Valid MethodArgumentNotValidException (blank customerId, blank paymentToken, non-positive quantity)
        CreateOrderRequest invalidBeanValRequest = new CreateOrderRequest(
                "   ",
                CustomerTier.STANDARD,
                null,
                "",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 0)));

        ResponseEntity<ApiErrorResponse> beanValResp =
                postOrder(invalidBeanValRequest, "idem-invalid-0", ApiErrorResponse.class);
        assertThat(beanValResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(beanValResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR.headerValue());
        assertThat(beanValResp.getBody()).isNotNull();
        assertThat(beanValResp.getBody().errorCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(beanValResp.getBody().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(beanValResp.getBody().details())
                .containsKeys("customerId", "paymentToken", "items[0].quantity");

        // 2. Service-level payment token invariant check -> 400 ORDER_VALIDATION_ERROR
        CreateOrderRequest badTokenRequest = new CreateOrderRequest(
                "cust-val-2",
                CustomerTier.STANDARD,
                null,
                "tok_declined_card",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1)));

        ResponseEntity<ApiErrorResponse> badTokenResp =
                postOrder(badTokenRequest, null, ApiErrorResponse.class);
        assertThat(badTokenResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badTokenResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR.headerValue());
        assertThat(badTokenResp.getBody()).isNotNull();
        assertThat(badTokenResp.getBody().errorCode()).isEqualTo("INVALID_PAYMENT_TOKEN");
        assertThat(badTokenResp.getBody().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);

        // 3. Malformed JSON -> HttpMessageNotReadableException -> 400 ORDER_VALIDATION_ERROR
        HttpHeaders rawHeaders = new HttpHeaders();
        rawHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<ApiErrorResponse> malformedJsonResp = restTemplate.exchange(
                ApiPaths.ORDERS,
                HttpMethod.POST,
                new HttpEntity<>("{\"customerId\": \"cust-1\", \"items\": [BROKEN_JSON", rawHeaders),
                ApiErrorResponse.class);
        assertThat(malformedJsonResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(malformedJsonResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR.headerValue());
        assertThat(malformedJsonResp.getBody()).isNotNull();
        assertThat(malformedJsonResp.getBody().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);
    }

    @Test
    void storeAppExercisesAll20ArchitecturalExecutionBranchesEndToEnd() {
        Set<ExecutionBranch> observedBranches = EnumSet.noneOf(ExecutionBranch.class);

        // --- Catalog (5) ---
        recordBranch(observedBranches, restTemplate.getForEntity(ApiPaths.PRODUCTS, CatalogPageResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.PRODUCTS + "?category=ELECTRONICS&minPrice=25.00&maxPrice=500.00&sort=PRICE_ASC",
                CatalogPageResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.productBySku(SEED_ACTIVE_SKU), ProductDetailResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.productBySku(SEED_DISCONTINUED_SKU), ProductDetailResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.productBySku("SKU-MISSING-999"), ApiErrorResponse.class));

        // --- Pricing (5) ---
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-101",
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-vip-202",
                        CustomerTier.VIP,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-103",
                        CustomerTier.STANDARD,
                        SEED_VALID_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-104",
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-105",
                        CustomerTier.STANDARD,
                        SEED_EXPIRED_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                ApiErrorResponse.class));

        // --- Inventory (5) ---
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.inventoryBySku(SEED_ACTIVE_SKU), InventoryStatusResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                ApiPaths.inventoryBySku(SEED_LOW_STOCK_SKU), InventoryStatusResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-0"),
                InventoryReserveResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-0"),
                InventoryReserveResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-0"),
                ApiErrorResponse.class));

        // --- Orders (5) ---
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-std-0",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_std_0",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                "idem-std-0",
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-vip-0",
                        CustomerTier.VIP,
                        SEED_VALID_PROMO_CODE,
                        "tok_valid_vip_0",
                        true,
                        List.of(new OrderItemRequest(SEED_SECONDARY_ACTIVE_SKU, 1))),
                "idem-vip-0",
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-replay",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_replay_001",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                SEED_REPLAY_IDEMPOTENCY_KEY,
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-oos-0",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_oos_0",
                        false,
                        List.of(new OrderItemRequest(SEED_OUT_OF_STOCK_SKU, 5))),
                "idem-oos-0",
                ApiErrorResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-invalid-0",
                        CustomerTier.STANDARD,
                        null,
                        "",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 0))),
                "idem-invalid-0",
                ApiErrorResponse.class));

        assertThat(observedBranches)
                .hasSize(20)
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(ExecutionBranch.class));
    }

    private <T> ResponseEntity<T> postOrder(
            CreateOrderRequest payload,
            String idempotencyKey,
            Class<T> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey);
        }
        return restTemplate.exchange(
                ApiPaths.ORDERS,
                HttpMethod.POST,
                new HttpEntity<>(payload, headers),
                responseType);
    }

    private static void recordBranch(Set<ExecutionBranch> observed, ResponseEntity<?> response) {
        String branchHeader = response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH);
        assertThat(branchHeader)
                .as("Response with status %s must emit X-Execution-Branch", response.getStatusCode())
                .isNotBlank();
        ExecutionBranch branch = ExecutionBranch.findByHeaderValue(branchHeader).orElseThrow();
        assertThat(response.getStatusCode().value()).isEqualTo(branch.expectedHttpStatus());
        observed.add(branch);
    }

    private static ProductEntity activeProduct(
            String sku,
            String name,
            String category,
            String unitPrice,
            int popularityScore,
            boolean featured) {
        return new ProductEntity(
                UUID.randomUUID().toString(),
                sku,
                name,
                category,
                name + " description",
                new BigDecimal(unitPrice),
                new BigDecimal("0.350"),
                popularityScore,
                featured,
                ProductStatus.ACTIVE,
                List.of(),
                SEED_NOW);
    }

    private static InventoryItemEntity inventoryItem(String sku, int availableQuantity, int lowStockThreshold) {
        return new InventoryItemEntity(
                UUID.randomUUID().toString(),
                sku,
                availableQuantity,
                0,
                lowStockThreshold,
                "WH-EAST",
                SEED_NOW);
    }

    private static OrderEntity buildCanonicalReplaySeedOrder() {
        OrderLineResponse line = new OrderLineResponse(
                SEED_ACTIVE_SKU,
                "Apex Noise-Canceling Headphones #1",
                1,
                new BigDecimal("79.99"),
                new BigDecimal("79.99"));
        BigDecimal subtotal = new BigDecimal("79.99");
        BigDecimal discount = new BigDecimal("0.00");
        BigDecimal shipping = new BigDecimal("7.99");
        BigDecimal tax = new BigDecimal("6.40");
        BigDecimal grandTotal = new BigDecimal("94.38");

        OrderResponse cachedPayloadDto = new OrderResponse(
                SEED_ORDER_ID,
                SEED_REPLAY_IDEMPOTENCY_KEY,
                true,
                "cust-ord-replay",
                CustomerTier.STANDARD,
                OrderStatus.CONFIRMED,
                false,
                79,
                List.of(line),
                subtotal,
                discount,
                shipping,
                tax,
                grandTotal,
                SEED_NOW);

        String cachedPayload;
        try {
            cachedPayload = ContractJson.mapper().writeValueAsString(cachedPayloadDto);
        } catch (JsonProcessingException ex) {
            throw new UncheckedIOException(ex);
        }

        OrderEntity order = new OrderEntity(
                SEED_ORDER_ID,
                "cust-ord-replay",
                CustomerTier.STANDARD,
                OrderStatus.CONFIRMED,
                false,
                SEED_REPLAY_IDEMPOTENCY_KEY,
                null,
                new OrderTotals(subtotal, discount, tax, shipping, grandTotal),
                79,
                cachedPayload,
                SEED_NOW);
        order.addItem(new OrderItemEntity(
                UUID.randomUUID().toString(),
                line.sku(),
                line.productName(),
                line.quantity(),
                line.unitPrice(),
                line.lineTotal()));
        return order;
    }

    private static OrderEntity buildMultiLineSeedOrder(String orderId, boolean vipExpedited) {
        OrderEntity order = new OrderEntity(
                orderId,
                "cust-" + orderId,
                vipExpedited ? CustomerTier.VIP : CustomerTier.STANDARD,
                vipExpedited ? OrderStatus.EXPEDITED_VIP : OrderStatus.CONFIRMED,
                vipExpedited,
                "idem-" + orderId,
                null,
                new OrderTotals(
                        new BigDecimal("209.98"),
                        vipExpedited ? new BigDecimal("21.00") : new BigDecimal("0.00"),
                        vipExpedited ? new BigDecimal("15.12") : new BigDecimal("16.80"),
                        new BigDecimal("0.00"),
                        vipExpedited ? new BigDecimal("204.10") : new BigDecimal("226.78")),
                vipExpedited ? 376 : 209,
                null,
                SEED_NOW);
        order.addItem(new OrderItemEntity(
                UUID.randomUUID().toString(),
                SEED_ACTIVE_SKU,
                "Apex Noise-Canceling Headphones #1",
                1,
                new BigDecimal("79.99"),
                new BigDecimal("79.99")));
        order.addItem(new OrderItemEntity(
                UUID.randomUUID().toString(),
                SEED_SECONDARY_ACTIVE_SKU,
                "Nova 4K Monitor #2",
                1,
                new BigDecimal("129.99"),
                new BigDecimal("129.99")));
        return order;
    }
}
