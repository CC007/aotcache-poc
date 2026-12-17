package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiHeaders.IDEMPOTENCY_KEY;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static com.example.aotcache.contract.ApiPaths.PRODUCTS;
import static com.example.aotcache.contract.ApiPaths.inventoryBySku;
import static com.example.aotcache.contract.ApiPaths.orderById;
import static com.example.aotcache.contract.ApiPaths.productBySku;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.OrderStatus.CONFIRMED;
import static com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_ACTIVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_DISCONTINUED_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_MISSING_ORDER_ID;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_ORDER_ID;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_REPLAY_IDEMPOTENCY_KEY;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_SECONDARY_ACTIVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_VALID_PROMO_CODE;
import static com.example.aotcache.store.support.StoreTestFixtures.seedAllStoreFixtures;
import static com.example.aotcache.store.web.OrderController.ORDER_FOUND_BRANCH;
import static com.example.aotcache.store.web.OrderController.ORDER_NOT_FOUND_BRANCH;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
@Import(OrderControllerIntegrationTest.FixedClockTestConfig.class)
@SuppressWarnings("NullAway.Init")
class OrderControllerIntegrationTest {

    private static final Instant FIXED_TEST_INSTANT = Instant.parse("2026-06-15T12:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockTestConfig {

        @Bean
        @Primary
        Clock testFixedClock() {
            return Clock.fixed(FIXED_TEST_INSTANT, ZoneOffset.UTC);
        }
    }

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
        seedAllStoreFixtures(
                productRepository,
                inventoryRepository,
                promoCodeRepository,
                orderRepository);
    }

    @Test
    void postOrdersStandardBranchPersistsOrderDeductsInventoryAndSupportsOrderLookup() {
        var stdSku = "SKU-0226";
        var initialStdAvailable = inventoryRepository.findBySku(stdSku).orElseThrow().getAvailableQuantity();
        var stdProduct = productRepository.findBySku(stdSku).orElseThrow();

        var stdRequest = new CreateOrderRequest(
                "cust-ord-std-1",
                STANDARD,
                null,
                "tok_live_valid_std_001",
                false,
                List.of(new OrderItemRequest(stdSku, 2)));

        var stdResponse = postOrder(stdRequest, "idem-int-std-001", OrderResponse.class);

        assertThat(stdResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(stdResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_CREATED_STANDARD.headerValue());

        var stdBody = requireNonNull(stdResponse.getBody());
        assertThat(stdBody.orderId()).startsWith("ORD-");
        assertThat(stdBody.idempotencyKey()).isEqualTo("idem-int-std-001");
        assertThat(stdBody.idempotentReplay()).isFalse();
        assertThat(stdBody.status()).isEqualTo(CONFIRMED);
        assertThat(stdBody.expedited()).isFalse();
        assertThat(stdBody.lines()).hasSize(1);

        var expectedStdSubtotal = stdProduct.getUnitPrice()
                .multiply(BigDecimal.valueOf(2))
                .setScale(2, RoundingMode.HALF_UP);
        assertThat(stdBody.subtotal()).isEqualByComparingTo(expectedStdSubtotal);
        assertThat(inventoryRepository.findBySku(stdSku).orElseThrow().getAvailableQuantity())
                .isEqualTo(initialStdAvailable - 2);

        var fetchedStd = restTemplate.getForEntity(orderById(stdBody.orderId()), OrderResponse.class);
        assertThat(fetchedStd.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetchedStd.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_FOUND_BRANCH);
        var fetchedStdBody = requireNonNull(fetchedStd.getBody());
        assertThat(fetchedStdBody.orderId()).isEqualTo(stdBody.orderId());
        assertThat(fetchedStdBody.grandTotal()).isEqualByComparingTo(stdBody.grandTotal());
        assertThat(fetchedStdBody.lines()).hasSize(1);
    }

    @Test
    void postOrdersExpeditedVipBranchPersistsPriorityOrderWithFreeShippingAndLoyaltyPoints() {
        var vipSku = "SKU-0227";
        var initialVipAvailable = inventoryRepository.findBySku(vipSku).orElseThrow().getAvailableQuantity();
        var vipRequest = new CreateOrderRequest(
                "cust-ord-vip-1",
                VIP,
                SEED_VALID_PROMO_CODE,
                "tok_valid_vip_0",
                true,
                List.of(new OrderItemRequest(vipSku, 3)));

        var vipResponse = postOrder(vipRequest, "idem-int-vip-001", OrderResponse.class);

        assertThat(vipResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(vipResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_CREATED_EXPEDITED_VIP.headerValue());

        var vipBody = requireNonNull(vipResponse.getBody());
        assertThat(vipBody.status()).isEqualTo(EXPEDITED_VIP);
        assertThat(vipBody.expedited()).isTrue();
        assertThat(vipBody.shippingFee()).isEqualByComparingTo("0.00");
        assertThat(vipBody.discountTotal()).isPositive();
        assertThat(vipBody.loyaltyPointsEarned()).isPositive();
        assertThat(inventoryRepository.findBySku(vipSku).orElseThrow().getAvailableQuantity())
                .isEqualTo(initialVipAvailable - 3);

        var fetchedVip = restTemplate.getForEntity(orderById(vipBody.orderId()), OrderResponse.class);
        assertThat(fetchedVip.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetchedVip.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_FOUND_BRANCH);
    }

    @Test
    void getOrderByIdEmitsOrderFoundForCanonicalSeedOrder() {
        var seedOrderOneResp = restTemplate.getForEntity(orderById(SEED_ORDER_ID), OrderResponse.class);
        assertThat(seedOrderOneResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(seedOrderOneResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_FOUND_BRANCH);
        var seedOrderOneBody = requireNonNull(seedOrderOneResp.getBody());
        assertThat(seedOrderOneBody.orderId()).isEqualTo(SEED_ORDER_ID);
        assertThat(seedOrderOneBody.lines()).hasSize(1);
    }

    @Test
    void getOrderByIdEmitsOrderFoundForMultiLineSeedOrders() {
        for (var i = 2; i <= 5; i++) {
            var seedOrderId = String.format("ord-seed-%03d", i);
            var seededResp = restTemplate.getForEntity(orderById(seedOrderId), OrderResponse.class);
            assertThat(seededResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(seededResp.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(ORDER_FOUND_BRANCH);
            var seededBody = requireNonNull(seededResp.getBody());
            assertThat(seededBody.orderId()).isEqualTo(seedOrderId);
            assertThat(seededBody.lines()).hasSize(2);
        }
    }

    @Test
    void getOrderByIdEmitsOrderNotFoundForUnknownOrderId() {
        var missingResp = restTemplate.getForEntity(orderById(SEED_MISSING_ORDER_ID), ApiErrorResponse.class);

        assertThat(missingResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_NOT_FOUND_BRANCH);
        var missingBody = requireNonNull(missingResp.getBody());
        assertThat(missingBody.status()).isEqualTo(404);
        assertThat(missingBody.errorCode()).isEqualTo(ORDER_NOT_FOUND_BRANCH);
        assertThat(missingBody.branch()).isNull();
        assertThat(missingBody.details())
                .containsEntry("orderId", SEED_MISSING_ORDER_ID);
    }

    @Test
    void repeatingIdempotencyKeyReturns200ReplayWithoutDoubleDeductingStock() {
        var sku = "SKU-0228";
        var stockBeforeFirst = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        var orderCountBeforeFirst = orderRepository.count();

        var request = new CreateOrderRequest(
                "cust-replay-test",
                STANDARD,
                null,
                "tok_live_replay_777",
                false,
                List.of(new OrderItemRequest(sku, 4)));

        var initialResp = postOrder(request, "idem-dedup-key-777", OrderResponse.class);
        assertThat(initialResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(initialResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_CREATED_STANDARD.headerValue());
        var initialBody = requireNonNull(initialResp.getBody());
        assertThat(initialBody.idempotentReplay()).isFalse();

        var persistedOrder = orderRepository.findByIdempotencyKey("idem-dedup-key-777").orElseThrow();
        assertThat(persistedOrder.getCachedResponsePayload()).isNotBlank();

        var stockAfterFirst = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        assertThat(stockAfterFirst).isEqualTo(stockBeforeFirst - 4);
        assertThat(orderRepository.count()).isEqualTo(orderCountBeforeFirst + 1);

        var replayResp = postOrder(request, "idem-dedup-key-777", OrderResponse.class);
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replayResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_IDEMPOTENT_REPLAY.headerValue());
        var replayBody = requireNonNull(replayResp.getBody());
        assertThat(replayBody.orderId()).isEqualTo(initialBody.orderId());
        assertThat(replayBody.idempotentReplay()).isTrue();
        assertThat(replayBody.grandTotal()).isEqualByComparingTo(initialBody.grandTotal());

        var stockAfterReplay = inventoryRepository.findBySku(sku).orElseThrow().getAvailableQuantity();
        assertThat(stockAfterReplay).isEqualTo(stockAfterFirst);
        assertThat(orderRepository.count()).isEqualTo(orderCountBeforeFirst + 1);
    }

    @Test
    void preSeededIdempotencyKeyReturnsCachedSnapshotWithoutMutatingInventory() {
        var seedActiveStockBefore = inventoryRepository.findBySku(SEED_ACTIVE_SKU)
                .orElseThrow()
                .getAvailableQuantity();
        var seededReplayResp = postOrder(
                new CreateOrderRequest(
                        "cust-ord-replay",
                        STANDARD,
                        null,
                        "tok_valid_replay_001",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                SEED_REPLAY_IDEMPOTENCY_KEY,
                OrderResponse.class);

        assertThat(seededReplayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(seededReplayResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_IDEMPOTENT_REPLAY.headerValue());
        var seededReplayBody = requireNonNull(seededReplayResp.getBody());
        assertThat(seededReplayBody.orderId()).isEqualTo(SEED_ORDER_ID);
        assertThat(seededReplayBody.idempotentReplay()).isTrue();
        assertThat(inventoryRepository.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                .isEqualTo(seedActiveStockBefore);
    }

    @Test
    void multiItemOrderInsufficientStockReturns409AndRollsBackEarlierItemStockDeductions() {
        var stockedFirstSku = "SKU-0229";
        var exhaustedSecondSku = SEED_OUT_OF_STOCK_SKU;

        var firstBefore = inventoryRepository.findBySku(stockedFirstSku).orElseThrow();
        var initialFirstAvailable = firstBefore.getAvailableQuantity();
        var initialFirstVersion = firstBefore.getVersion();
        assertThat(initialFirstAvailable).isGreaterThanOrEqualTo(100);
        assertThat(inventoryRepository.findBySku(exhaustedSecondSku).orElseThrow().getAvailableQuantity())
                .isZero();

        var orderCountBefore = orderRepository.count();

        // Request out-of-order (exhausted SKU-OOS-001 first, stocked SKU-0229 second);
        // deterministic ascending SKU reservation processes SKU-0229 first and rolls back on SKU-OOS-001.
        var multiItemFailRequest = new CreateOrderRequest(
                "cust-rollback-test",
                STANDARD,
                null,
                "tok_live_rollback_1",
                false,
                List.of(
                        new OrderItemRequest(exhaustedSecondSku, 1),
                        new OrderItemRequest(stockedFirstSku, 7)));

        var conflictResp = postOrder(multiItemFailRequest, "idem-rollback-attempt-1", ApiErrorResponse.class);

        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_REJECTED_INSUFFICIENT_STOCK.headerValue());
        var conflictBody = requireNonNull(conflictResp.getBody());
        assertThat(conflictBody.errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(conflictBody.branch()).isEqualTo(ORDER_REJECTED_INSUFFICIENT_STOCK);
        assertThat(conflictBody.details()).containsEntry("sku", exhaustedSecondSku);

        var firstAfter = inventoryRepository.findBySku(stockedFirstSku).orElseThrow();
        assertThat(firstAfter.getAvailableQuantity())
                .as("Earlier item stock deduction must be rolled back when subsequent item fails stock check")
                .isEqualTo(initialFirstAvailable);
        assertThat(firstAfter.getVersion()).isEqualTo(initialFirstVersion);
        assertThat(orderRepository.count()).isEqualTo(orderCountBefore);
        assertThat(orderRepository.findByIdempotencyKey("idem-rollback-attempt-1")).isEmpty();
    }

    @Test
    void duplicateSkuLinesExceedingAvailableStockReturn409OrderRejectedInsufficientStock() {
        var scarceSku = SEED_LOW_STOCK_SKU;
        var initialAvailable = inventoryRepository.findBySku(scarceSku).orElseThrow().getAvailableQuantity();
        assertThat(initialAvailable).isEqualTo(6);

        var duplicateLineRequest = new CreateOrderRequest(
                "cust-dup-sku-oos",
                STANDARD,
                null,
                "tok_live_dup_sku_1",
                false,
                List.of(
                        new OrderItemRequest(scarceSku, 4),
                        new OrderItemRequest(scarceSku, 4)));

        var conflictResp = postOrder(duplicateLineRequest, "idem-dup-sku-oos-1", ApiErrorResponse.class);

        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_REJECTED_INSUFFICIENT_STOCK.headerValue());
        assertThat(conflictResp.getBody()).isNotNull();
        assertThat(conflictResp.getBody().details())
                .containsEntry("sku", scarceSku)
                .containsEntry("requestedQuantity", "8")
                .containsEntry("availableQuantity", "6");
        assertThat(inventoryRepository.findBySku(scarceSku).orElseThrow().getAvailableQuantity())
                .isEqualTo(initialAvailable);
    }

    @Test
    void postOrdersBeanValidationFailureEmits400OrderValidationErrorBranch() {
        var invalidBeanValRequest = new CreateOrderRequest(
                "   ",
                STANDARD,
                null,
                "",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 0)));

        var beanValResp = postOrder(invalidBeanValRequest, "idem-invalid-0", ApiErrorResponse.class);

        assertThat(beanValResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(beanValResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var beanValBody = requireNonNull(beanValResp.getBody());
        assertThat(beanValBody.errorCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(beanValBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
        assertThat(beanValBody.details())
                .containsKeys("customerId", "paymentToken", "items[0].quantity");
    }

    @Test
    void postOrdersMalformedJsonEmits400OrderValidationErrorBranch() {
        var rawHeaders = new HttpHeaders();
        rawHeaders.setContentType(MediaType.APPLICATION_JSON);

        var malformedJsonResp = restTemplate.exchange(
                ORDERS,
                HttpMethod.POST,
                new HttpEntity<>("{\"customerId\": \"cust-1\", \"items\": [BROKEN_JSON", rawHeaders),
                ApiErrorResponse.class);

        assertThat(malformedJsonResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(malformedJsonResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var malformedBody = requireNonNull(malformedJsonResp.getBody());
        assertThat(malformedBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void postOrdersDeclinedPaymentTokenEmits400OrderValidationErrorBranch() {
        var badTokenRequest = new CreateOrderRequest(
                "cust-val-2",
                STANDARD,
                null,
                "tok_declined_card",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1)));

        var badTokenResp = postOrder(badTokenRequest, null, ApiErrorResponse.class);

        assertThat(badTokenResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badTokenResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var badTokenBody = requireNonNull(badTokenResp.getBody());
        assertThat(badTokenBody.errorCode()).isEqualTo("INVALID_PAYMENT_TOKEN");
        assertThat(badTokenBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void postOrdersBlankIdempotencyKeyEmits400OrderValidationErrorBranch() {
        var validOrderPayload = new CreateOrderRequest(
                "cust-val-idem",
                STANDARD,
                null,
                "tok_valid_idem_1",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1)));

        var blankIdemResp = postOrder(validOrderPayload, "   ", ApiErrorResponse.class);
        assertThat(blankIdemResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blankIdemResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var blankIdemBody = requireNonNull(blankIdemResp.getBody());
        assertThat(blankIdemBody.errorCode()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(blankIdemBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void postOrdersOversizedIdempotencyKeyEmits400OrderValidationErrorBranch() {
        var validOrderPayload = new CreateOrderRequest(
                "cust-val-idem",
                STANDARD,
                null,
                "tok_valid_idem_1",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1)));

        var oversizedIdemResp = postOrder(validOrderPayload, "k".repeat(129), ApiErrorResponse.class);
        assertThat(oversizedIdemResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(oversizedIdemResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var oversizedIdemBody = requireNonNull(oversizedIdemResp.getBody());
        assertThat(oversizedIdemBody.errorCode()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(oversizedIdemBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void postOrdersUnknownSkuEmits400OrderValidationErrorBranch() {
        var unknownSkuResp = postOrder(
                new CreateOrderRequest(
                        "cust-val-sku",
                        STANDARD,
                        null,
                        "tok_valid_sku_1",
                        false,
                        List.of(new OrderItemRequest("SKU-UNKNOWN-999", 1))),
                "idem-unknown-sku-1",
                ApiErrorResponse.class);
        assertThat(unknownSkuResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unknownSkuResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var unknownSkuBody = requireNonNull(unknownSkuResp.getBody());
        assertThat(unknownSkuBody.errorCode()).isEqualTo("INVALID_SKU");
        assertThat(unknownSkuBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void postOrdersDiscontinuedSkuEmits400OrderValidationErrorBranch() {
        var discontinuedSkuResp = postOrder(
                new CreateOrderRequest(
                        "cust-val-disc",
                        STANDARD,
                        null,
                        "tok_valid_disc_1",
                        false,
                        List.of(new OrderItemRequest(SEED_DISCONTINUED_SKU, 1))),
                "idem-disc-sku-1",
                ApiErrorResponse.class);
        assertThat(discontinuedSkuResp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(discontinuedSkuResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var discontinuedSkuBody = requireNonNull(discontinuedSkuResp.getBody());
        assertThat(discontinuedSkuBody.errorCode()).isEqualTo("DISCONTINUED_SKU");
        assertThat(discontinuedSkuBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
    }

    @Test
    void storeAppExercisesAll20ArchitecturalExecutionBranchesEndToEnd() {
        var observedBranches = EnumSet.noneOf(ExecutionBranch.class);

        recordBranch(observedBranches, restTemplate.getForEntity(PRODUCTS, CatalogPageResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                PRODUCTS + "?category=ELECTRONICS&minPrice=25.00&maxPrice=500.00&sort=PRICE_ASC",
                CatalogPageResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                productBySku(SEED_ACTIVE_SKU), ProductDetailResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                productBySku(SEED_DISCONTINUED_SKU), ProductDetailResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                productBySku("SKU-MISSING-999"), ApiErrorResponse.class));

        recordBranch(observedBranches, restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-101",
                        STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-vip-202",
                        VIP,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-103",
                        STANDARD,
                        SEED_VALID_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-104",
                        STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))),
                PriceQuoteResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-105",
                        STANDARD,
                        SEED_EXPIRED_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                ApiErrorResponse.class));

        recordBranch(observedBranches, restTemplate.getForEntity(
                inventoryBySku(SEED_ACTIVE_SKU), InventoryStatusResponse.class));
        recordBranch(observedBranches, restTemplate.getForEntity(
                inventoryBySku(SEED_LOW_STOCK_SKU), InventoryStatusResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-0"),
                InventoryReserveResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-0"),
                InventoryReserveResponse.class));
        recordBranch(observedBranches, restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-0"),
                ApiErrorResponse.class));

        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-std-0",
                        STANDARD,
                        null,
                        "tok_valid_std_0",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                "idem-std-0",
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-vip-0",
                        VIP,
                        SEED_VALID_PROMO_CODE,
                        "tok_valid_vip_0",
                        true,
                        List.of(new OrderItemRequest(SEED_SECONDARY_ACTIVE_SKU, 1))),
                "idem-vip-0",
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-replay",
                        STANDARD,
                        null,
                        "tok_valid_replay_001",
                        false,
                        List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))),
                SEED_REPLAY_IDEMPOTENCY_KEY,
                OrderResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-oos-0",
                        STANDARD,
                        null,
                        "tok_valid_oos_0",
                        false,
                        List.of(new OrderItemRequest(SEED_OUT_OF_STOCK_SKU, 5))),
                "idem-oos-0",
                ApiErrorResponse.class));
        recordBranch(observedBranches, postOrder(
                new CreateOrderRequest(
                        "cust-ord-invalid-0",
                        STANDARD,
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
            @Nullable String idempotencyKey,
            Class<T> responseType) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set(IDEMPOTENCY_KEY, idempotencyKey);
        }
        return restTemplate.exchange(
                ORDERS,
                HttpMethod.POST,
                new HttpEntity<>(payload, headers),
                responseType);
    }

    private static void recordBranch(Set<ExecutionBranch> observed, ResponseEntity<?> response) {
        var branchHeader = response.getHeaders().getFirst(EXECUTION_BRANCH);
        assertThat(branchHeader)
                .as("Response with status %s must emit X-Execution-Branch", response.getStatusCode())
                .isNotBlank();
        var branch = ExecutionBranch.findByHeaderValue(branchHeader).orElseThrow();
        assertThat(response.getStatusCode().value()).isEqualTo(branch.expectedHttpStatus());
        observed.add(branch);
    }
}
