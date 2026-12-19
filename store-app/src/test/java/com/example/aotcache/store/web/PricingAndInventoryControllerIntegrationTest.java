package com.example.aotcache.store.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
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
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.support.StoreTestFixtures;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:pricing_inventory_it;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
            "spring.datasource.driver-class-name=org.h2.Driver",
            "spring.datasource.username=sa",
            "spring.datasource.password=",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
class PricingAndInventoryControllerIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @BeforeEach
    void setUp() {
        StoreTestFixtures.seedCatalogPricingAndInventory(
                productRepository,
                inventoryRepository,
                promoCodeRepository);
    }

    @Test
    void postPricingQuoteStandardBranchReturns200WithExactBigDecimalTotals() {
        ProductEntity product = productRepository.findBySku(StoreTestFixtures.SEED_ACTIVE_SKU).orElseThrow();
        int quantity = 2;
        BigDecimal expectedSubtotal = product.getUnitPrice()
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
                List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, quantity)));

        ResponseEntity<PriceQuoteResponse> response =
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, request, PriceQuoteResponse.class);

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
        ProductEntity product = productRepository.findBySku(StoreTestFixtures.SEED_SECONDARY_ACTIVE_SKU).orElseThrow();
        BigDecimal expectedSubtotal = product.getUnitPrice().setScale(2, RoundingMode.HALF_UP);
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
                List.of(new QuoteItemRequest(StoreTestFixtures.SEED_SECONDARY_ACTIVE_SKU, 1)));

        ResponseEntity<PriceQuoteResponse> vipResponse =
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, vipRequest, PriceQuoteResponse.class);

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
        BigDecimal expectedSubtotal = product.getUnitPrice()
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
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, bulkRequest, PriceQuoteResponse.class);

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
        BigDecimal expectedSubtotal = product.getUnitPrice()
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
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, validPromoReq, PriceQuoteResponse.class);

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
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, expiredPromoReq, ApiErrorResponse.class);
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
                List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 1)));

        ResponseEntity<ApiErrorResponse> minSpendResp =
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, underMinSpendReq, ApiErrorResponse.class);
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
                restTemplate.postForEntity(ApiPaths.PRICING_QUOTE, invalidPromoReq, ApiErrorResponse.class);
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
                restTemplate.getForEntity(ApiPaths.inventoryBySku("SKU-0003"), InventoryStatusResponse.class);
        assertThat(inStockResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inStockResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.INVENTORY_IN_STOCK.headerValue());
        assertThat(inStockResp.getBody()).isNotNull();
        assertThat(inStockResp.getBody().sku()).isEqualTo("SKU-0003");
        assertThat(inStockResp.getBody().lowStockAlert()).isFalse();
        assertThat(inStockResp.getBody().availableQuantity())
                .isGreaterThan(inStockResp.getBody().scarcityThreshold());

        // Low-stock SKU -> INVENTORY_LOW_STOCK_ALERT
        ResponseEntity<InventoryStatusResponse> lowStockResp =
                restTemplate.getForEntity(ApiPaths.inventoryBySku("SKU-0175"), InventoryStatusResponse.class);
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
        // 1. RESERVE_FULL on high-capacity SKU-0239 (seeded with 1,000,000 units)
        InventoryItemEntity beforeFull = inventoryRepository.findBySku("SKU-0239").orElseThrow();
        assertThat(beforeFull.getAvailableQuantity()).isEqualTo(1_000_000);
        Long versionBeforeFull = beforeFull.getVersion();

        InventoryReserveRequest fullReq = new InventoryReserveRequest("SKU-0239", 12, false, "cust-res-1");
        ResponseEntity<InventoryReserveResponse> fullResp = restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE, fullReq, InventoryReserveResponse.class);

        assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fullResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_FULL.headerValue());
        assertThat(fullResp.getBody()).isNotNull();
        assertThat(fullResp.getBody().status()).isEqualTo(ReservationStatus.RESERVED_FULL);
        assertThat(fullResp.getBody().reservedQuantity()).isEqualTo(12);
        assertThat(fullResp.getBody().remainingAvailable()).isEqualTo(999_988);
        assertThat(fullResp.getBody().reservationId()).startsWith("resv-");

        InventoryItemEntity afterFull = inventoryRepository.findBySku("SKU-0239").orElseThrow();
        assertThat(afterFull.getVersion()).isGreaterThan(versionBeforeFull);
        assertThat(afterFull.getAvailableQuantity()).isEqualTo(999_988);

        // 2. RESERVE_PARTIAL_ALLOWED on scarce SKU-0241 (seeded with available=4 <= lowStockThreshold=10)
        InventoryReserveRequest partialScarceReq = new InventoryReserveRequest("SKU-0241", 6, true, "cust-res-2");
        ResponseEntity<InventoryReserveResponse> partialScarceResp = restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE, partialScarceReq, InventoryReserveResponse.class);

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
                ApiPaths.INVENTORY_RESERVE, partialScarceReq, ApiErrorResponse.class);
        assertThat(exhaustedResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exhaustedResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        assertThat(exhaustedResp.getBody()).isNotNull();
        assertThat(exhaustedResp.getBody().branch()).isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK);

        // 3. RESERVE_OUT_OF_STOCK when allowPartial=false and available < requested (SKU-0242 has available=4)
        InventoryReserveRequest disallowPartialReq = new InventoryReserveRequest("SKU-0242", 10, false, "cust-res-3");
        ResponseEntity<ApiErrorResponse> conflictResp = restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE, disallowPartialReq, ApiErrorResponse.class);
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        assertThat(inventoryRepository.findBySku("SKU-0242").orElseThrow().getAvailableQuantity())
                .as("Rejected reservation must leave available stock untouched")
                .isEqualTo(4);

        // 4. Optimistic locking check on concurrent entity modification
        InventoryItemEntity staleSnapshot = inventoryRepository.findBySku("SKU-0240").orElseThrow();
        restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest("SKU-0240", 2, false, "cust-concurrent"),
                InventoryReserveResponse.class);
        staleSnapshot.reserveUpTo(1, false, Instant.now());
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(staleSnapshot))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void canonicalBranchScenarioTemplateFixturesTriggerAll10PricingAndInventoryBranches() {
        // Pricing 1: QUOTE_STANDARD (cust-std-101, STANDARD, null, SKU-HOT-001 x 1)
        ResponseEntity<PriceQuoteResponse> stdQuote = restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-101",
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 1))),
                PriceQuoteResponse.class);
        assertThat(stdQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stdQuote.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_STANDARD.headerValue());

        // Pricing 2: QUOTE_VIP_TIER (cust-vip-202, VIP, null, SKU-HOT-001 x 2)
        ResponseEntity<PriceQuoteResponse> vipQuote = restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-vip-202",
                        CustomerTier.VIP,
                        null,
                        List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class);
        assertThat(vipQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vipQuote.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_VIP_TIER.headerValue());

        // Pricing 3: QUOTE_PROMO_APPLIED (cust-std-103, STANDARD, FLASH10, SKU-HOT-001 x 2)
        ResponseEntity<PriceQuoteResponse> promoQuote = restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-103",
                        CustomerTier.STANDARD,
                        StoreTestFixtures.SEED_VALID_PROMO_CODE,
                        List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class);
        assertThat(promoQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(promoQuote.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_APPLIED.headerValue());

        // Pricing 4: QUOTE_BULK_DISCOUNT (cust-std-104, STANDARD, null, SKU-HOT-002 x 6)
        ResponseEntity<PriceQuoteResponse> bulkQuote = restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-104",
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteItemRequest(StoreTestFixtures.SEED_SECONDARY_ACTIVE_SKU, 6))),
                PriceQuoteResponse.class);
        assertThat(bulkQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bulkQuote.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_BULK_DISCOUNT.headerValue());

        // Pricing 5: QUOTE_PROMO_REJECTED (cust-std-105, STANDARD, EXPIRED99, SKU-HOT-001 x 1)
        ResponseEntity<ApiErrorResponse> rejectedQuote = restTemplate.postForEntity(
                ApiPaths.PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-105",
                        CustomerTier.STANDARD,
                        StoreTestFixtures.SEED_EXPIRED_PROMO_CODE,
                        List.of(new QuoteItemRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 1))),
                ApiErrorResponse.class);
        assertThat(rejectedQuote.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(rejectedQuote.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED.headerValue());

        // Inventory 1: INVENTORY_IN_STOCK (GET /api/inventory/SKU-HOT-001)
        ResponseEntity<InventoryStatusResponse> inStock = restTemplate.getForEntity(
                ApiPaths.inventoryBySku(StoreTestFixtures.SEED_ACTIVE_SKU),
                InventoryStatusResponse.class);
        assertThat(inStock.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inStock.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.INVENTORY_IN_STOCK.headerValue());

        // Inventory 2: INVENTORY_LOW_STOCK_ALERT (GET /api/inventory/SKU-LOW-001)
        ResponseEntity<InventoryStatusResponse> lowStock = restTemplate.getForEntity(
                ApiPaths.inventoryBySku(StoreTestFixtures.SEED_LOW_STOCK_SKU),
                InventoryStatusResponse.class);
        assertThat(lowStock.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lowStock.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT.headerValue());

        // Inventory 3: RESERVE_FULL (SKU-HOT-001, qty 1, allowPartial=false)
        ResponseEntity<InventoryReserveResponse> reserveFull = restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest(StoreTestFixtures.SEED_ACTIVE_SKU, 1, false, "cust-res-0"),
                InventoryReserveResponse.class);
        assertThat(reserveFull.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reserveFull.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_FULL.headerValue());

        // Inventory 4: RESERVE_PARTIAL_ALLOWED (SKU-SCARCE-001, qty 50, allowPartial=true across 25 consecutive calls)
        for (int i = 0; i < 25; i++) {
            ResponseEntity<InventoryReserveResponse> reservePartial = restTemplate.postForEntity(
                    ApiPaths.INVENTORY_RESERVE,
                    new InventoryReserveRequest(StoreTestFixtures.SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-" + i),
                    InventoryReserveResponse.class);
            assertThat(reservePartial.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(reservePartial.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_PARTIAL_ALLOWED.headerValue());
        }

        // Inventory 5: RESERVE_OUT_OF_STOCK (SKU-OOS-001, qty 2, allowPartial=false)
        ResponseEntity<ApiErrorResponse> reserveOos = restTemplate.postForEntity(
                ApiPaths.INVENTORY_RESERVE,
                new InventoryReserveRequest(StoreTestFixtures.SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-0"),
                ApiErrorResponse.class);
        assertThat(reserveOos.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(reserveOos.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
    }

    @Test
    void sustainedHighVolumeReservationsReliablyTriggerFullPartialAndOutOfStockWithoutDepletingPool() {
        // Verify 1,000+ repeated calls across RESERVE_FULL, RESERVE_PARTIAL_ALLOWED, and RESERVE_OUT_OF_STOCK
        // never exhaust the seeded benchmark SKU pools prematurely.
        for (int i = 0; i < 400; i++) {
            ResponseEntity<InventoryReserveResponse> fullResp = restTemplate.postForEntity(
                    ApiPaths.INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0238", 1, false, "bench-full-" + i),
                    InventoryReserveResponse.class);
            assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(fullResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_FULL.headerValue());
        }

        for (int i = 0; i < 400; i++) {
            // SKU-0244 is seeded with 100,000 units; requesting 200,000 with allowPartial=true
            // allocates MAX_PARTIAL_RESERVATION_UNITS (1) per call -> sustainable for 99,950+ calls!
            ResponseEntity<InventoryReserveResponse> partialResp = restTemplate.postForEntity(
                    ApiPaths.INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0244", 200_000, true, "bench-partial-" + i),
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
                    ApiPaths.INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0247", 1, true, "bench-oos-" + i),
                    ApiErrorResponse.class);
            assertThat(oosResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(oosResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.RESERVE_OUT_OF_STOCK.headerValue());
        }

        InventoryItemEntity afterPartialPool = inventoryRepository.findBySku("SKU-0244").orElseThrow();
        assertThat(afterPartialPool.getAvailableQuantity())
                .isEqualTo(100_000 - (400 * InventoryItemEntity.MAX_PARTIAL_RESERVATION_UNITS));
        assertThat(afterPartialPool.getReservedQuantity())
                .isEqualTo(400 * InventoryItemEntity.MAX_PARTIAL_RESERVATION_UNITS);
    }
}
