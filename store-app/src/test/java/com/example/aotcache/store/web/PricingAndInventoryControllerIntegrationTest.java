package com.example.aotcache.store.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.contract.ReservationStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PricingAndInventoryControllerIntegrationTest {

    @TempDir
    static Path tempDbDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("store.db.dir", () -> tempDbDir.toAbsolutePath().toString());
        registry.add("store.db.clean-on-startup", () -> "true");
        registry.add("store.db.seed-on-startup", () -> "true");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Test
    void postPricingQuoteStandardBranchReturns200WithExactBigDecimalTotals() {
        ProductEntity product = productRepository.findBySku("SKU-0001").orElseThrow();
        int quantity = 2;
        BigDecimal expectedSubtotal = product.getBasePrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedShipping = expectedSubtotal.compareTo(new BigDecimal("100.00")) >= 0
                ? new BigDecimal("0.00")
                : new BigDecimal("7.99");
        BigDecimal expectedTax = expectedSubtotal.multiply(new BigDecimal("0.08"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedGrandTotal = expectedSubtotal.add(expectedShipping).add(expectedTax);

        PriceQuoteRequest request = new PriceQuoteRequest(
                "cust-std-101",
                CustomerTier.STANDARD,
                null,
                List.of(new QuoteItemRequest("SKU-0001", quantity)));

        ResponseEntity<PriceQuoteResponse> response =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, request, PriceQuoteResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_STANDARD.headerValue());

        PriceQuoteResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.appliedBranch()).isEqualTo(ExecutionBranch.QUOTE_STANDARD);
        assertThat(body.customerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(body.appliedPromoCode()).isNull();
        assertThat(body.lines()).hasSize(1);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.tierDiscount()).isEqualByComparingTo("0.00");
        assertThat(body.promoDiscount()).isEqualByComparingTo("0.00");
        assertThat(body.bulkDiscountTotal()).isEqualByComparingTo("0.00");
        assertThat(body.shippingFee()).isEqualByComparingTo(expectedShipping);
        assertThat(body.taxAmount()).isEqualByComparingTo(expectedTax);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
        assertThat(body.currency()).isEqualTo("USD");
        assertThat(body.quotedAt()).isNotNull();
    }

    @Test
    void postPricingQuoteVipTierBranchAppliesLoyaltyDiscountAndFreeShipping() {
        ProductEntity product = productRepository.findBySku("SKU-0002").orElseThrow();
        BigDecimal expectedSubtotal = product.getBasePrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedTierDiscount = expectedSubtotal.multiply(new BigDecimal("0.10"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discounted = expectedSubtotal.subtract(expectedTierDiscount);
        BigDecimal expectedTax = discounted.multiply(new BigDecimal("0.08"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedGrandTotal = discounted.add(expectedTax);

        PriceQuoteRequest vipRequest = new PriceQuoteRequest(
                "cust-vip-202",
                CustomerTier.VIP,
                null,
                List.of(new QuoteItemRequest("SKU-0002", 1)));

        ResponseEntity<PriceQuoteResponse> vipResponse =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, vipRequest, PriceQuoteResponse.class);

        assertThat(vipResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vipResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_VIP_TIER.headerValue());

        PriceQuoteResponse body = vipResponse.getBody();
        assertThat(body).isNotNull();
        assertThat(body.appliedBranch()).isEqualTo(ExecutionBranch.QUOTE_VIP_TIER);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.tierDiscount()).isEqualByComparingTo(expectedTierDiscount);
        assertThat(body.shippingFee()).isEqualByComparingTo("0.00");
        assertThat(body.taxAmount()).isEqualByComparingTo(expectedTax);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
    }

    @Test
    void postPricingQuoteBulkDiscountBranchAppliesQuantityBreak() {
        ProductEntity product = productRepository.findBySku("SKU-0003").orElseThrow();
        int quantity = 10;
        BigDecimal expectedSubtotal = product.getBasePrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedBulkDiscount = expectedSubtotal.multiply(new BigDecimal("0.12"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discounted = expectedSubtotal.subtract(expectedBulkDiscount);
        BigDecimal expectedShipping = discounted.compareTo(new BigDecimal("100.00")) >= 0
                ? new BigDecimal("0.00")
                : new BigDecimal("7.99");
        BigDecimal expectedTax = discounted.multiply(new BigDecimal("0.08"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedGrandTotal = discounted.add(expectedShipping).add(expectedTax);

        PriceQuoteRequest bulkRequest = new PriceQuoteRequest(
                "cust-bulk-303",
                CustomerTier.STANDARD,
                null,
                List.of(new QuoteItemRequest("SKU-0003", quantity)));

        ResponseEntity<PriceQuoteResponse> response =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, bulkRequest, PriceQuoteResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_BULK_DISCOUNT.headerValue());

        PriceQuoteResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.appliedBranch()).isEqualTo(ExecutionBranch.QUOTE_BULK_DISCOUNT);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.bulkDiscountTotal()).isEqualByComparingTo(expectedBulkDiscount);
        assertThat(body.lines().getFirst().bulkDiscount()).isEqualByComparingTo(expectedBulkDiscount);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
    }

    @Test
    void postPricingQuotePromoAppliedAndPromoRejectedBranches() {
        ProductEntity product = productRepository.findBySku("SKU-0004").orElseThrow();
        int quantity = 4;
        BigDecimal expectedSubtotal = product.getBasePrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        assertThat(expectedSubtotal).isGreaterThanOrEqualTo(new BigDecimal("100.00"));

        // SAVE20 gives flat $20.00 off orders >= $100.00
        BigDecimal expectedPromoDiscount = new BigDecimal("20.00");
        BigDecimal discounted = expectedSubtotal.subtract(expectedPromoDiscount);
        BigDecimal expectedShipping = discounted.compareTo(new BigDecimal("100.00")) >= 0
                ? new BigDecimal("0.00")
                : new BigDecimal("7.99");
        BigDecimal expectedTax = discounted.multiply(new BigDecimal("0.08"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal expectedGrandTotal = discounted.add(expectedShipping).add(expectedTax);

        PriceQuoteRequest validPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                CustomerTier.STANDARD,
                "save20",
                List.of(new QuoteItemRequest("SKU-0004", quantity)));

        ResponseEntity<PriceQuoteResponse> appliedResp =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, validPromoReq, PriceQuoteResponse.class);

        assertThat(appliedResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(appliedResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_APPLIED.headerValue());
        assertThat(appliedResp.getBody()).isNotNull();
        assertThat(appliedResp.getBody().appliedPromoCode()).isEqualTo("SAVE20");
        assertThat(appliedResp.getBody().promoDiscount()).isEqualByComparingTo("20.00");
        assertThat(appliedResp.getBody().grandTotal()).isEqualByComparingTo(expectedGrandTotal);

        // Expired promo code -> 422 QUOTE_PROMO_REJECTED
        PriceQuoteRequest expiredPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                CustomerTier.STANDARD,
                "EXPIRED20",
                List.of(new QuoteItemRequest("SKU-0004", quantity)));

        ResponseEntity<ApiErrorResponse> expiredResp =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, expiredPromoReq, ApiErrorResponse.class);
        assertThat(expiredResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(expiredResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED.headerValue());
        assertThat(expiredResp.getBody()).isNotNull();
        assertThat(expiredResp.getBody().errorCode()).isEqualTo("PROMO_EXPIRED");
        assertThat(expiredResp.getBody().branch()).isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED);

        // Minimum spend not met -> 422 QUOTE_PROMO_REJECTED (HIGHROLLER100 requires $500.00)
        PriceQuoteRequest underMinSpendReq = new PriceQuoteRequest(
                "cust-promo-404",
                CustomerTier.VIP,
                "HIGHROLLER100",
                List.of(new QuoteItemRequest("SKU-0001", 1)));

        ResponseEntity<ApiErrorResponse> minSpendResp =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, underMinSpendReq, ApiErrorResponse.class);
        assertThat(minSpendResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(minSpendResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED.headerValue());
        assertThat(minSpendResp.getBody()).isNotNull();
        assertThat(minSpendResp.getBody().errorCode()).isEqualTo("PROMO_MIN_SPEND_NOT_MET");
        assertThat(minSpendResp.getBody().details()).containsKey("minimumSpend");

        // Unknown promo code -> 422 QUOTE_PROMO_REJECTED
        PriceQuoteRequest invalidPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                CustomerTier.STANDARD,
                "UNKNOWN_COUPON_99",
                List.of(new QuoteItemRequest("SKU-0004", quantity)));

        ResponseEntity<ApiErrorResponse> invalidResp =
                restTemplate.postForEntity(ApiHeaders.PRICING_QUOTE_PATH, invalidPromoReq, ApiErrorResponse.class);
        assertThat(invalidResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(invalidResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED.headerValue());
        assertThat(invalidResp.getBody()).isNotNull();
        assertThat(invalidResp.getBody().errorCode()).isEqualTo("PROMO_INVALID");
    }

    @Test
    void getInventoryStatusExercisesInStockAndLowStockAlertBranches() {
        // Healthy stock SKU -> INVENTORY_IN_STOCK
        ResponseEntity<InventoryStatusResponse> inStockResp =
                restTemplate.getForEntity("/api/inventory/SKU-0001", InventoryStatusResponse.class);
        assertThat(inStockResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inStockResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.INVENTORY_IN_STOCK.headerValue());
        assertThat(inStockResp.getBody()).isNotNull();
        assertThat(inStockResp.getBody().sku()).isEqualTo("SKU-0001");
        assertThat(inStockResp.getBody().lowStockAlert()).isFalse();
        assertThat(inStockResp.getBody().availableQuantity())
                .isGreaterThan(inStockResp.getBody().scarcityThreshold());

        // Low-stock SKU -> INVENTORY_LOW_STOCK_ALERT
        ResponseEntity<InventoryStatusResponse> lowStockResp =
                restTemplate.getForEntity("/api/inventory/SKU-0175", InventoryStatusResponse.class);
        assertThat(lowStockResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lowStockResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT.headerValue());
        assertThat(lowStockResp.getBody()).isNotNull();
        assertThat(lowStockResp.getBody().sku()).isEqualTo("SKU-0175");
        assertThat(lowStockResp.getBody().lowStockAlert()).isTrue();
        assertThat(lowStockResp.getBody().availableQuantity())
                .isLessThanOrEqualTo(lowStockResp.getBody().scarcityThreshold());
    }

    @Test
    void postInventoryReserveExercisesFullPartialAndOutOfStockWithOptimisticLocking() {
        // 1. RESERVE_FULL on high-capacity SKU-0236 (seeded with 1,000,000 units)
        InventoryItemEntity beforeFull = inventoryRepository.findBySku("SKU-0236").orElseThrow();
        assertThat(beforeFull.getAvailableQuantity()).isEqualTo(1_000_000);
        Long versionBeforeFull = beforeFull.getVersion();

        InventoryReserveRequest fullReq = new InventoryReserveRequest("SKU-0236", 12, false, "cust-res-1");
        ResponseEntity<InventoryReserveResponse> fullResp = restTemplate.postForEntity(
                ApiHeaders.INVENTORY_RESERVE_PATH, fullReq, InventoryReserveResponse.class);

        assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fullResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_FULL.headerValue());
        assertThat(fullResp.getBody()).isNotNull();
        assertThat(fullResp.getBody().status()).isEqualTo(ReservationStatus.RESERVED_FULL);
        assertThat(fullResp.getBody().reservedQuantity()).isEqualTo(12);
        assertThat(fullResp.getBody().remainingAvailable()).isEqualTo(999_988);
        assertThat(fullResp.getBody().reservationId()).startsWith("resv-");

        InventoryItemEntity afterFull = inventoryRepository.findBySku("SKU-0236").orElseThrow();
        assertThat(afterFull.getVersion()).isGreaterThan(versionBeforeFull);
        assertThat(afterFull.getAvailableQuantity()).isEqualTo(999_988);

        // 2. RESERVE_PARTIAL_ALLOWED on scarce SKU-0241 (seeded with available=4)
        InventoryReserveRequest partialScarceReq = new InventoryReserveRequest("SKU-0241", 6, true, "cust-res-2");
        ResponseEntity<InventoryReserveResponse> partialScarceResp = restTemplate.postForEntity(
                ApiHeaders.INVENTORY_RESERVE_PATH, partialScarceReq, InventoryReserveResponse.class);

        assertThat(partialScarceResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(partialScarceResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_PARTIAL_ALLOWED.headerValue());
        assertThat(partialScarceResp.getBody()).isNotNull();
        assertThat(partialScarceResp.getBody().status()).isEqualTo(ReservationStatus.RESERVED_PARTIAL);
        assertThat(partialScarceResp.getBody().requestedQuantity()).isEqualTo(6);
        assertThat(partialScarceResp.getBody().reservedQuantity()).isEqualTo(4);
        assertThat(partialScarceResp.getBody().remainingAvailable()).isZero();

        // Subsequent call on depleted SKU-0241 even with allowPartial=true -> 409 RESERVE_OUT_OF_STOCK
        ResponseEntity<ApiErrorResponse> exhaustedResp = restTemplate.postForEntity(
                ApiHeaders.INVENTORY_RESERVE_PATH, partialScarceReq, ApiErrorResponse.class);
        assertThat(exhaustedResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exhaustedResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        assertThat(exhaustedResp.getBody()).isNotNull();
        assertThat(exhaustedResp.getBody().branch()).isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK);

        // 3. RESERVE_OUT_OF_STOCK when allowPartial=false and available < requested (SKU-0242 has available=4)
        InventoryReserveRequest disallowPartialReq = new InventoryReserveRequest("SKU-0242", 10, false, "cust-res-3");
        ResponseEntity<ApiErrorResponse> conflictResp = restTemplate.postForEntity(
                ApiHeaders.INVENTORY_RESERVE_PATH, disallowPartialReq, ApiErrorResponse.class);
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        assertThat(inventoryRepository.findBySku("SKU-0242").orElseThrow().getAvailableQuantity())
                .as("Rejected reservation must leave available stock untouched")
                .isEqualTo(4);

        // 4. Optimistic locking check on concurrent entity modification
        InventoryItemEntity staleSnapshot = inventoryRepository.findBySku("SKU-0237").orElseThrow();
        restTemplate.postForEntity(
                ApiHeaders.INVENTORY_RESERVE_PATH,
                new InventoryReserveRequest("SKU-0237", 2, false, "cust-concurrent"),
                InventoryReserveResponse.class);
        staleSnapshot.reserveUpTo(1, false, Instant.now());
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(staleSnapshot))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void sustainedHighVolumeReservationsReliablyTriggerFullPartialAndOutOfStockWithoutDepletingPool() {
        // Verify 1,000+ repeated calls across RESERVE_FULL, RESERVE_PARTIAL_ALLOWED, and RESERVE_OUT_OF_STOCK
        // never exhaust the seeded benchmark SKU pools prematurely.
        for (int i = 0; i < 400; i++) {
            ResponseEntity<InventoryReserveResponse> fullResp = restTemplate.postForEntity(
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    new InventoryReserveRequest("SKU-0238", 1, false, "bench-full-" + i),
                    InventoryReserveResponse.class);
            assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(fullResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_FULL.headerValue());
        }

        for (int i = 0; i < 400; i++) {
            // SKU-0243 is seeded with 100,000 units; requesting 200,000 with allowPartial=true
            // allocates MAX_PARTIAL_RESERVATION_UNITS (5) per call -> sustainable for 20,000 calls!
            ResponseEntity<InventoryReserveResponse> partialResp = restTemplate.postForEntity(
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    new InventoryReserveRequest("SKU-0243", 200_000, true, "bench-partial-" + i),
                    InventoryReserveResponse.class);
            assertThat(partialResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(partialResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_PARTIAL_ALLOWED.headerValue());
            assertThat(partialResp.getBody()).isNotNull();
            assertThat(partialResp.getBody().reservedQuantity())
                    .isEqualTo(InventoryItemEntity.MAX_PARTIAL_RESERVATION_UNITS);
        }

        for (int i = 0; i < 250; i++) {
            ResponseEntity<ApiErrorResponse> oosResp = restTemplate.postForEntity(
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    new InventoryReserveRequest("SKU-0246", 1, true, "bench-oos-" + i),
                    ApiErrorResponse.class);
            assertThat(oosResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(oosResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        }

        InventoryItemEntity afterPartialPool = inventoryRepository.findBySku("SKU-0243").orElseThrow();
        assertThat(afterPartialPool.getAvailableQuantity()).isEqualTo(100_000 - (400 * 5));
        assertThat(afterPartialPool.getReservedQuantity()).isEqualTo(400 * 5);
    }
}
