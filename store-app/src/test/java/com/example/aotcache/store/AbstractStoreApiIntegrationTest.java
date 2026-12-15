package com.example.aotcache.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.store.contract.ApiErrorResponse;
import com.example.aotcache.store.contract.BranchTelemetryResponse;
import com.example.aotcache.store.contract.CreateOrderRequest;
import com.example.aotcache.store.contract.CreateOrderRequest.OrderItemRequest;
import com.example.aotcache.store.contract.DatabaseEngine;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.HealthMetadataResponse;
import com.example.aotcache.store.contract.InventoryReserveRequest;
import com.example.aotcache.store.contract.InventoryReserveResponse;
import com.example.aotcache.store.contract.InventoryStatusResponse;
import com.example.aotcache.store.contract.OrderResponse;
import com.example.aotcache.store.contract.PricingQuoteRequest;
import com.example.aotcache.store.contract.PricingQuoteResponse;
import com.example.aotcache.store.contract.ProductCatalogResponse;
import com.example.aotcache.store.contract.ProductCategory;
import com.example.aotcache.store.contract.ProductDetailResponse;
import com.example.aotcache.store.contract.ProductSummaryResponse;
import com.example.aotcache.store.contract.QuoteLineItemRequest;
import com.example.aotcache.store.persistence.StoreDataSeeder;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

abstract class AbstractStoreApiIntegrationTest {

    @Autowired
    protected TestRestTemplate restTemplate;

    protected abstract DatabaseEngine expectedEngine();

    protected abstract Path expectedDbDirectory();

    @Test
    void verifiesPersistenceSeedingHealthAndEveryExecutionBranch() throws Exception {
        // 1. Health & persistence file verification
        ResponseEntity<HealthMetadataResponse> healthResp =
                restTemplate.getForEntity("/api/health", HealthMetadataResponse.class);
        assertBranch(healthResp, HttpStatus.OK, ExecutionBranch.HEALTH_READY);

        HealthMetadataResponse health = healthResp.getBody();
        assertThat(health).isNotNull();
        assertThat(health.status()).isEqualTo("UP");
        assertThat(health.databaseEngine()).isEqualTo(expectedEngine());
        assertThat(Path.of(health.databaseDirectory())).isEqualTo(expectedDbDirectory().toAbsolutePath().normalize());
        assertThat(Files.exists(Path.of(health.databaseFilePath()))).isTrue();
        assertThat(Files.size(Path.of(health.databaseFilePath()))).isGreaterThan(0L);
        assertThat(health.seededCounts().products()).isEqualTo(StoreDataSeeder.SEEDED_PRODUCT_COUNT);
        assertThat(health.seededCounts().inventoryItems()).isEqualTo(StoreDataSeeder.SEEDED_PRODUCT_COUNT);
        assertThat(health.seededCounts().promoCodes()).isEqualTo(StoreDataSeeder.SEEDED_PROMO_COUNT);
        assertThat(health.seededCounts().orders()).isGreaterThanOrEqualTo(StoreDataSeeder.SEEDED_BASELINE_ORDER_COUNT);
        assertThat(health.jvmInputArguments()).isNotNull();

        // 2. Catalog endpoints & branches
        ResponseEntity<ProductCatalogResponse> hotResp =
                restTemplate.getForEntity("/api/products", ProductCatalogResponse.class);
        assertBranch(hotResp, HttpStatus.OK, ExecutionBranch.CATALOG_FAST_HOT_LIST);
        assertThat(hotResp.getBody()).isNotNull();
        assertThat(hotResp.getBody().items()).isNotEmpty().allMatch(ProductSummaryResponse::featured);

        ResponseEntity<ProductCatalogResponse> filteredAscResp = restTemplate.getForEntity(
                "/api/products?category=GAMING&minPrice=50&maxPrice=350&sort=PRICE_ASC",
                ProductCatalogResponse.class);
        assertBranch(filteredAscResp, HttpStatus.OK, ExecutionBranch.CATALOG_FILTERED_SORTED);
        List<ProductSummaryResponse> gamingAsc = filteredAscResp.getBody().items();
        assertThat(gamingAsc).isNotEmpty();
        assertThat(gamingAsc).allSatisfy(item -> {
            assertThat(item.category()).isEqualTo(ProductCategory.GAMING);
            assertThat(item.price()).isBetween(new BigDecimal("50.00"), new BigDecimal("350.00"));
        });
        for (int i = 1; i < gamingAsc.size(); i++) {
            assertThat(gamingAsc.get(i).price()).isGreaterThanOrEqualTo(gamingAsc.get(i - 1).price());
        }

        ResponseEntity<ProductCatalogResponse> filteredDescResp = restTemplate.getForEntity(
                "/api/products?category=ELECTRONICS&sort=PRICE_DESC",
                ProductCatalogResponse.class);
        assertBranch(filteredDescResp, HttpStatus.OK, ExecutionBranch.CATALOG_FILTERED_SORTED);
        List<ProductSummaryResponse> elecDesc = filteredDescResp.getBody().items();
        assertThat(elecDesc).hasSizeGreaterThan(2);
        assertThat(elecDesc.get(0).price()).isGreaterThanOrEqualTo(elecDesc.get(1).price());

        ResponseEntity<ProductDetailResponse> activeDetailResp =
                restTemplate.getForEntity("/api/products/ELEC-001", ProductDetailResponse.class);
        assertBranch(activeDetailResp, HttpStatus.OK, ExecutionBranch.PRODUCT_DETAIL_ACTIVE);
        assertThat(activeDetailResp.getBody().active()).isTrue();
        assertThat(activeDetailResp.getBody().availableStock()).isGreaterThan(10);

        ResponseEntity<ProductDetailResponse> discontinuedDetailResp =
                restTemplate.getForEntity("/api/products/ELEC-048", ProductDetailResponse.class);
        assertBranch(discontinuedDetailResp, HttpStatus.OK, ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED);
        assertThat(discontinuedDetailResp.getBody().discontinued()).isTrue();
        assertThat(discontinuedDetailResp.getBody().replacementSkus()).containsExactly("ELEC-001", "ELEC-002");

        ResponseEntity<ApiErrorResponse> missingProductResp =
                restTemplate.getForEntity("/api/products/UNKNOWN-999", ApiErrorResponse.class);
        assertBranch(missingProductResp, HttpStatus.NOT_FOUND, ExecutionBranch.PRODUCT_NOT_FOUND);

        // 3. Pricing quote branches
        ResponseEntity<PricingQuoteResponse> standardQuoteResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("ELEC-001", 1)), "STANDARD", null),
                PricingQuoteResponse.class);
        assertBranch(standardQuoteResp, HttpStatus.OK, ExecutionBranch.QUOTE_STANDARD);
        assertThat(standardQuoteResp.getBody().discountAmount()).isEqualByComparingTo("0.00");

        ResponseEntity<PricingQuoteResponse> bulkQuoteResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("APPR-002", 5)), "STANDARD", null),
                PricingQuoteResponse.class);
        assertBranch(bulkQuoteResp, HttpStatus.OK, ExecutionBranch.QUOTE_BULK_DISCOUNT);
        assertThat(bulkQuoteResp.getBody().discountAmount()).isGreaterThan(BigDecimal.ZERO);

        ResponseEntity<PricingQuoteResponse> vipQuoteResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("HOME-003", 2)), "PLATINUM", null),
                PricingQuoteResponse.class);
        assertBranch(vipQuoteResp, HttpStatus.OK, ExecutionBranch.QUOTE_VIP_TIER);
        assertThat(vipQuoteResp.getBody().shippingAmount()).isEqualByComparingTo("0.00");

        ResponseEntity<PricingQuoteResponse> promoAppliedResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("GAME-010", 2)), "STANDARD", "SUMMER20"),
                PricingQuoteResponse.class);
        assertBranch(promoAppliedResp, HttpStatus.OK, ExecutionBranch.QUOTE_PROMO_APPLIED);
        assertThat(promoAppliedResp.getBody().appliedPromoCode()).isEqualTo("SUMMER20");

        ResponseEntity<ApiErrorResponse> expiredPromoResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("GAME-010", 2)), "STANDARD", "EXPIRED15"),
                ApiErrorResponse.class);
        assertBranch(expiredPromoResp, HttpStatus.UNPROCESSABLE_ENTITY, ExecutionBranch.QUOTE_PROMO_REJECTED);

        ResponseEntity<ApiErrorResponse> minSpendPromoResp = restTemplate.postForEntity(
                "/api/pricing/quote",
                new PricingQuoteRequest(List.of(new QuoteLineItemRequest("ELEC-001", 1)), "STANDARD", "MEGA25"),
                ApiErrorResponse.class);
        assertBranch(minSpendPromoResp, HttpStatus.UNPROCESSABLE_ENTITY, ExecutionBranch.QUOTE_PROMO_REJECTED);

        // 4. Inventory status & reservation branches
        ResponseEntity<InventoryStatusResponse> inStockResp =
                restTemplate.getForEntity("/api/inventory/OUTD-001", InventoryStatusResponse.class);
        assertBranch(inStockResp, HttpStatus.OK, ExecutionBranch.INVENTORY_IN_STOCK);
        assertThat(inStockResp.getBody().lowStockAlert()).isFalse();

        ResponseEntity<InventoryStatusResponse> lowStockResp =
                restTemplate.getForEntity("/api/inventory/OUTD-036", InventoryStatusResponse.class);
        assertBranch(lowStockResp, HttpStatus.OK, ExecutionBranch.INVENTORY_LOW_STOCK_ALERT);
        assertThat(lowStockResp.getBody().lowStockAlert()).isTrue();

        ResponseEntity<ApiErrorResponse> unknownInventoryResp =
                restTemplate.getForEntity("/api/inventory/MISSING-SKU", ApiErrorResponse.class);
        assertBranch(unknownInventoryResp, HttpStatus.NOT_FOUND, ExecutionBranch.PRODUCT_NOT_FOUND);

        ResponseEntity<InventoryReserveResponse> reserveFullResp = restTemplate.postForEntity(
                "/api/inventory/reserve",
                new InventoryReserveRequest("OUTD-002", 4, false),
                InventoryReserveResponse.class);
        assertBranch(reserveFullResp, HttpStatus.OK, ExecutionBranch.RESERVE_FULL);
        assertThat(reserveFullResp.getBody().reservedQuantity()).isEqualTo(4);
        assertThat(reserveFullResp.getBody().partial()).isFalse();

        // Scarce item OUTD-037 starts with 3 available -> requesting 6 with allowPartial=true reserves 3
        ResponseEntity<InventoryReserveResponse> reservePartialResp = restTemplate.postForEntity(
                "/api/inventory/reserve",
                new InventoryReserveRequest("OUTD-037", 6, true),
                InventoryReserveResponse.class);
        assertBranch(reservePartialResp, HttpStatus.OK, ExecutionBranch.RESERVE_PARTIAL_ALLOWED);
        assertThat(reservePartialResp.getBody().reservedQuantity()).isEqualTo(3);
        assertThat(reservePartialResp.getBody().remainingAvailableStock()).isZero();
        assertThat(reservePartialResp.getBody().partial()).isTrue();

        // Scarce item OUTD-038 has 3 available -> requesting 5 with allowPartial=false returns 409 Conflict
        ResponseEntity<ApiErrorResponse> reserveConflictResp = restTemplate.postForEntity(
                "/api/inventory/reserve",
                new InventoryReserveRequest("OUTD-038", 5, false),
                ApiErrorResponse.class);
        assertBranch(reserveConflictResp, HttpStatus.CONFLICT, ExecutionBranch.RESERVE_OUT_OF_STOCK);

        // 5. Order endpoints & transactional rollback / idempotency / concurrency
        ResponseEntity<ApiErrorResponse> invalidOrderResp = restTemplate.postForEntity(
                "/api/orders",
                new CreateOrderRequest(
                        "cust-100",
                        "STANDARD",
                        false,
                        null,
                        "INVALID_CARD",
                        null,
                        List.of(new OrderItemRequest("ELEC-003", 1))
                ),
                ApiErrorResponse.class);
        assertBranch(invalidOrderResp, HttpStatus.BAD_REQUEST, ExecutionBranch.ORDER_VALIDATION_ERROR);

        String idemKey = "idem-" + UUID.randomUUID();
        HttpHeaders orderHeaders = new HttpHeaders();
        orderHeaders.set("Idempotency-Key", idemKey);
        CreateOrderRequest standardOrderReq = new CreateOrderRequest(
                "cust-201",
                "STANDARD",
                false,
                "FLASH10",
                "tok_visa_ok_201",
                null,
                List.of(new OrderItemRequest("ELEC-004", 2))
        );

        ResponseEntity<OrderResponse> createdStandardResp = restTemplate.exchange(
                "/api/orders",
                HttpMethod.POST,
                new HttpEntity<>(standardOrderReq, orderHeaders),
                OrderResponse.class);
        assertBranch(createdStandardResp, HttpStatus.CREATED, ExecutionBranch.ORDER_CREATED_STANDARD);
        String createdOrderId = createdStandardResp.getBody().orderId();
        assertThat(createdOrderId).startsWith("ORD-");

        // Replay with identical Idempotency-Key returns 200 OK and does not re-deduct stock
        InventoryStatusResponse stockAfterFirstOrder =
                restTemplate.getForObject("/api/inventory/ELEC-004", InventoryStatusResponse.class);
        ResponseEntity<OrderResponse> replayResp = restTemplate.exchange(
                "/api/orders",
                HttpMethod.POST,
                new HttpEntity<>(standardOrderReq, orderHeaders),
                OrderResponse.class);
        assertBranch(replayResp, HttpStatus.OK, ExecutionBranch.ORDER_IDEMPOTENT_REPLAY);
        assertThat(replayResp.getBody().orderId()).isEqualTo(createdOrderId);
        InventoryStatusResponse stockAfterReplay =
                restTemplate.getForObject("/api/inventory/ELEC-004", InventoryStatusResponse.class);
        assertThat(stockAfterReplay.availableStock()).isEqualTo(stockAfterFirstOrder.availableStock());

        // VIP / expedited order branch
        CreateOrderRequest vipOrderReq = new CreateOrderRequest(
                "cust-vip-9",
                "VIP",
                true,
                null,
                "tok_amex_vip_9",
                "idem-vip-" + UUID.randomUUID(),
                List.of(new OrderItemRequest("GAME-005", 1))
        );
        ResponseEntity<OrderResponse> createdVipResp =
                restTemplate.postForEntity("/api/orders", vipOrderReq, OrderResponse.class);
        assertBranch(createdVipResp, HttpStatus.CREATED, ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP);
        assertThat(createdVipResp.getBody().expedited()).isTrue();
        assertThat(createdVipResp.getBody().loyaltyPointsEarned()).isGreaterThan(0);

        // Multi-line order where second SKU is out-of-stock must roll back stock deduction on first SKU!
        InventoryStatusResponse beforeRollback =
                restTemplate.getForObject("/api/inventory/HOME-006", InventoryStatusResponse.class);
        CreateOrderRequest insufficientOrderReq = new CreateOrderRequest(
                "cust-rollback",
                "STANDARD",
                false,
                null,
                "tok_mc_valid",
                null,
                List.of(
                        new OrderItemRequest("HOME-006", 2),
                        new OrderItemRequest("HOME-044", 1) // seeded with 0 stock
                )
        );
        ResponseEntity<ApiErrorResponse> insufficientResp =
                restTemplate.postForEntity("/api/orders", insufficientOrderReq, ApiErrorResponse.class);
        assertBranch(insufficientResp, HttpStatus.CONFLICT, ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK);
        InventoryStatusResponse afterRollback =
                restTemplate.getForObject("/api/inventory/HOME-006", InventoryStatusResponse.class);
        assertThat(afterRollback.availableStock()).isEqualTo(beforeRollback.availableStock());

        // Order lookup branches
        ResponseEntity<OrderResponse> foundOrderResp =
                restTemplate.getForEntity("/api/orders/" + createdOrderId, OrderResponse.class);
        assertBranch(foundOrderResp, HttpStatus.OK, ExecutionBranch.ORDER_FOUND);
        assertThat(foundOrderResp.getBody().orderId()).isEqualTo(createdOrderId);

        ResponseEntity<ApiErrorResponse> missingOrderResp =
                restTemplate.getForEntity("/api/orders/ORD-DOES-NOT-EXIST", ApiErrorResponse.class);
        assertBranch(missingOrderResp, HttpStatus.NOT_FOUND, ExecutionBranch.ORDER_NOT_FOUND);

        // 6. Concurrent write burst test (ensures zero SQLITE_BUSY / lock errors under burst checkout)
        runConcurrentOrderBurst();

        // 7. Verify telemetry registry recorded every single ExecutionBranch
        ResponseEntity<BranchTelemetryResponse> telemetryResp =
                restTemplate.getForEntity("/api/telemetry/branches", BranchTelemetryResponse.class);
        assertThat(telemetryResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        BranchTelemetryResponse telemetry = telemetryResp.getBody();
        assertThat(telemetry).isNotNull();

        Set<ExecutionBranch> allBranches = EnumSet.allOf(ExecutionBranch.class);
        for (ExecutionBranch branch : allBranches) {
            assertThat(telemetry.counts().getOrDefault(branch.name(), 0L))
                    .as("Expected telemetry count > 0 for branch %s", branch)
                    .isGreaterThan(0L);
        }
    }

    private void runConcurrentOrderBurst() throws Exception {
        int threads = 8;
        int ordersToSubmit = 16;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<ResponseEntity<OrderResponse>>> tasks = new ArrayList<>();
            for (int i = 0; i < ordersToSubmit; i++) {
                final int idx = i;
                tasks.add(() -> {
                    CreateOrderRequest req = new CreateOrderRequest(
                            "burst-cust-" + idx,
                            (idx % 3 == 0) ? "VIP" : "STANDARD",
                            idx % 2 == 0,
                            null,
                            "tok_burst_ok_" + idx,
                            "burst-idem-" + idx + "-" + UUID.randomUUID(),
                            List.of(new OrderItemRequest("APPR-001", 1))
                    );
                    return restTemplate.postForEntity("/api/orders", req, OrderResponse.class);
                });
            }
            List<Future<ResponseEntity<OrderResponse>>> futures = pool.invokeAll(tasks);
            for (Future<ResponseEntity<OrderResponse>> future : futures) {
                ResponseEntity<OrderResponse> resp = future.get();
                assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
                assertThat(resp.getHeaders().getFirst(ExecutionBranch.HEADER_NAME))
                        .isIn(
                                ExecutionBranch.ORDER_CREATED_STANDARD.name(),
                                ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP.name());
            }
        }
    }

    private static void assertBranch(
            ResponseEntity<?> response,
            HttpStatus expectedStatus,
            ExecutionBranch expectedBranch
    ) {
        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertThat(response.getHeaders().getFirst(ExecutionBranch.HEADER_NAME))
                .isEqualTo(expectedBranch.name());
    }
}
