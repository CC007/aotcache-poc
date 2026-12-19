package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static com.example.aotcache.contract.ApiPaths.inventoryBySku;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_BULK_DISCOUNT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_APPLIED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_VIP_TIER;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_FULL;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_PARTIAL;
import static com.example.aotcache.store.domain.InventoryItemEntity.MAX_PARTIAL_RESERVATION_UNITS;
import static com.example.aotcache.store.service.PricingService.BULK_TIER_TWO_RATE;
import static com.example.aotcache.store.service.PricingService.CURRENCY_USD;
import static com.example.aotcache.store.service.PricingService.FREE_SHIPPING_THRESHOLD;
import static com.example.aotcache.store.service.PricingService.STANDARD_SHIPPING_FEE;
import static com.example.aotcache.store.service.PricingService.TAX_RATE;
import static com.example.aotcache.store.service.PricingService.VIP_DISCOUNT_RATE;
import static com.example.aotcache.store.service.PricingService.ZERO;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_ACTIVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_SECONDARY_ACTIVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_VALID_PROMO_CODE;
import static com.example.aotcache.store.support.StoreTestFixtures.seedCatalogPricingAndInventory;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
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
@Import(PricingAndInventoryControllerIntegrationTest.FixedClockTestConfig.class)
@SuppressWarnings("NullAway.Init")
class PricingAndInventoryControllerIntegrationTest {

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

    @BeforeEach
    void setUp() {
        seedCatalogPricingAndInventory(
                productRepository,
                inventoryRepository,
                promoCodeRepository);
    }

    @Test
    void postPricingQuoteStandardBranchReturns200WithExactBigDecimalTotals() {
        var product = productRepository.findBySku(SEED_ACTIVE_SKU).orElseThrow();
        var quantity = 2;
        var expectedSubtotal = product.getUnitPrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        var expectedShipping = expectedSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0
                ? ZERO
                : STANDARD_SHIPPING_FEE;
        var expectedTax = expectedSubtotal.multiply(TAX_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var expectedGrandTotal = expectedSubtotal.add(expectedShipping).add(expectedTax);

        var request = new PriceQuoteRequest(
                "cust-std-101",
                STANDARD,
                null,
                List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, quantity)));

        var response = restTemplate.postForEntity(PRICING_QUOTE, request, PriceQuoteResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_STANDARD.headerValue());

        var body = requireNonNull(response.getBody());
        assertThat(body.appliedBranch()).isEqualTo(QUOTE_STANDARD);
        assertThat(body.customerTier()).isEqualTo(STANDARD);
        assertThat(body.appliedPromoCode()).isNull();
        assertThat(body.lines()).hasSize(1);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.tierDiscount()).isEqualByComparingTo(ZERO);
        assertThat(body.promoDiscount()).isEqualByComparingTo(ZERO);
        assertThat(body.bulkDiscountTotal()).isEqualByComparingTo(ZERO);
        assertThat(body.shippingFee()).isEqualByComparingTo(expectedShipping);
        assertThat(body.taxAmount()).isEqualByComparingTo(expectedTax);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
        assertThat(body.currency()).isEqualTo(CURRENCY_USD);
        assertThat(body.quotedAt()).isNotNull();
    }

    @Test
    void postPricingQuoteVipTierBranchAppliesLoyaltyDiscountAndFreeShipping() {
        var product = productRepository.findBySku(SEED_SECONDARY_ACTIVE_SKU).orElseThrow();
        var expectedSubtotal = product.getUnitPrice().setScale(2, RoundingMode.HALF_UP);
        var expectedTierDiscount = expectedSubtotal.multiply(VIP_DISCOUNT_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var discounted = expectedSubtotal.subtract(expectedTierDiscount);
        var expectedTax = discounted.multiply(TAX_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var expectedGrandTotal = discounted.add(expectedTax);

        var vipRequest = new PriceQuoteRequest(
                "cust-vip-202",
                VIP,
                null,
                List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 1)));

        var vipResponse = restTemplate.postForEntity(PRICING_QUOTE, vipRequest, PriceQuoteResponse.class);

        assertThat(vipResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vipResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_VIP_TIER.headerValue());

        var body = requireNonNull(vipResponse.getBody());
        assertThat(body.appliedBranch()).isEqualTo(QUOTE_VIP_TIER);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.tierDiscount()).isEqualByComparingTo(expectedTierDiscount);
        assertThat(body.shippingFee()).isEqualByComparingTo(ZERO);
        assertThat(body.taxAmount()).isEqualByComparingTo(expectedTax);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
    }

    @Test
    void postPricingQuoteBulkDiscountBranchAppliesQuantityBreak() {
        var product = productRepository.findBySku("SKU-0003").orElseThrow();
        var quantity = 10;
        var expectedSubtotal = product.getUnitPrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        var expectedBulkDiscount = expectedSubtotal.multiply(BULK_TIER_TWO_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var discounted = expectedSubtotal.subtract(expectedBulkDiscount);
        var expectedShipping = discounted.compareTo(FREE_SHIPPING_THRESHOLD) >= 0
                ? ZERO
                : STANDARD_SHIPPING_FEE;
        var expectedTax = discounted.multiply(TAX_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var expectedGrandTotal = discounted.add(expectedShipping).add(expectedTax);

        var bulkRequest = new PriceQuoteRequest(
                "cust-bulk-303",
                STANDARD,
                null,
                List.of(new QuoteItemRequest("SKU-0003", quantity)));

        var response = restTemplate.postForEntity(PRICING_QUOTE, bulkRequest, PriceQuoteResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_BULK_DISCOUNT.headerValue());

        var body = requireNonNull(response.getBody());
        assertThat(body.appliedBranch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(body.subtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(body.bulkDiscountTotal()).isEqualByComparingTo(expectedBulkDiscount);
        assertThat(body.lines().getFirst().bulkDiscount()).isEqualByComparingTo(expectedBulkDiscount);
        assertThat(body.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
    }

    @Test
    void postPricingQuotePromoAppliedBranchAppliesValidCoupon() {
        var product = productRepository.findBySku("SKU-0004").orElseThrow();
        var quantity = 4;
        var expectedSubtotal = product.getUnitPrice()
                .multiply(BigDecimal.valueOf(quantity))
                .setScale(2, RoundingMode.HALF_UP);
        assertThat(expectedSubtotal).isGreaterThanOrEqualTo(FREE_SHIPPING_THRESHOLD);

        var expectedPromoDiscount = new BigDecimal("20.00");
        var discounted = expectedSubtotal.subtract(expectedPromoDiscount);
        var expectedShipping = discounted.compareTo(FREE_SHIPPING_THRESHOLD) >= 0
                ? ZERO
                : STANDARD_SHIPPING_FEE;
        var expectedTax = discounted.multiply(TAX_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        var expectedGrandTotal = discounted.add(expectedShipping).add(expectedTax);

        var validPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                STANDARD,
                "save20",
                List.of(new QuoteItemRequest("SKU-0004", quantity)));

        var appliedResp = restTemplate.postForEntity(PRICING_QUOTE, validPromoReq, PriceQuoteResponse.class);

        assertThat(appliedResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(appliedResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_APPLIED.headerValue());
        var appliedBody = requireNonNull(appliedResp.getBody());
        assertThat(appliedBody.appliedPromoCode()).isEqualTo("SAVE20");
        assertThat(appliedBody.promoDiscount()).isEqualByComparingTo("20.00");
        assertThat(appliedBody.grandTotal()).isEqualByComparingTo(expectedGrandTotal);
    }

    @Test
    void postPricingQuoteRejectsTotalQuantityOverflowWith400() {
        var request = new PriceQuoteRequest(
                "cust-overflow", STANDARD, null,
                List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, Integer.MAX_VALUE),
                        new QuoteItemRequest(SEED_ACTIVE_SKU, 1)));

        var response = restTemplate.postForEntity(PRICING_QUOTE, request, ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().errorCode()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().message()).isEqualTo("Total quote quantity exceeds the maximum supported value");
    }

    @Test
    void postPricingQuotePromoRejectedBranchReturns422ForExpiredCoupon() {
        var expiredPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                STANDARD,
                "EXPIRED20",
                List.of(new QuoteItemRequest("SKU-0004", 4)));

        var expiredResp = restTemplate.postForEntity(PRICING_QUOTE, expiredPromoReq, ApiErrorResponse.class);
        assertThat(expiredResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(expiredResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
        var expiredBody = requireNonNull(expiredResp.getBody());
        assertThat(expiredBody.errorCode()).isEqualTo("PROMO_EXPIRED");
        assertThat(expiredBody.branch()).isEqualTo(QUOTE_PROMO_REJECTED);
    }

    @Test
    void postPricingQuotePromoRejectedBranchReturns422WhenUnderMinimumSpend() {
        var underMinSpendReq = new PriceQuoteRequest(
                "cust-promo-404",
                VIP,
                "HIGHROLLER100",
                List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1)));

        var minSpendResp =
                restTemplate.postForEntity(PRICING_QUOTE, underMinSpendReq, ApiErrorResponse.class);
        assertThat(minSpendResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(minSpendResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
        var minSpendBody = requireNonNull(minSpendResp.getBody());
        assertThat(minSpendBody.errorCode()).isEqualTo("PROMO_MIN_SPEND_NOT_MET");
        assertThat(minSpendBody.details()).containsKey("minimumSpend");
    }

    @Test
    void postPricingQuotePromoRejectedBranchReturns422ForUnknownCoupon() {
        var invalidPromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                STANDARD,
                "UNKNOWN_COUPON_99",
                List.of(new QuoteItemRequest("SKU-0004", 4)));

        var invalidResp = restTemplate.postForEntity(PRICING_QUOTE, invalidPromoReq, ApiErrorResponse.class);
        assertThat(invalidResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(invalidResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
        assertThat(requireNonNull(invalidResp.getBody()).errorCode()).isEqualTo("PROMO_INVALID");
    }

    @Test
    void postPricingQuotePromoRejectedBranchReturns422ForInactiveCoupon() {
        var inactivePromoReq = new PriceQuoteRequest(
                "cust-promo-404",
                STANDARD,
                "DISABLED30",
                List.of(new QuoteItemRequest("SKU-0004", 4)));

        var inactiveResp = restTemplate.postForEntity(PRICING_QUOTE, inactivePromoReq, ApiErrorResponse.class);
        assertThat(inactiveResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(inactiveResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
        assertThat(requireNonNull(inactiveResp.getBody()).errorCode()).isEqualTo("PROMO_INACTIVE");
    }

    @Test
    void getInventoryStatusReturnsInStockForHealthySku() {
        var inStockResp = restTemplate.getForEntity(inventoryBySku("SKU-0003"), InventoryStatusResponse.class);
        assertThat(inStockResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inStockResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(INVENTORY_IN_STOCK.headerValue());
        var inStockBody = requireNonNull(inStockResp.getBody());
        assertThat(inStockBody.sku()).isEqualTo("SKU-0003");
        assertThat(inStockBody.lowStockAlert()).isFalse();
        assertThat(inStockBody.availableQuantity())
                .isGreaterThan(inStockBody.scarcityThreshold());
    }

    @Test
    void getInventoryStatusReturnsLowStockAlertWhenAvailableWithinThreshold() {
        var lowStockResp =
                restTemplate.getForEntity(inventoryBySku("SKU-0175"), InventoryStatusResponse.class);
        assertThat(lowStockResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lowStockResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(INVENTORY_LOW_STOCK_ALERT.headerValue());
        var lowStockBody = requireNonNull(lowStockResp.getBody());
        assertThat(lowStockBody.sku()).isEqualTo("SKU-0175");
        assertThat(lowStockBody.lowStockAlert()).isTrue();
        assertThat(lowStockBody.availableQuantity())
                .isLessThanOrEqualTo(lowStockBody.scarcityThreshold());
    }

    @Test
    void postInventoryReserveFullBranchAtomicallyUpdatesStockAndIncrementsVersion() {
        var beforeFull = inventoryRepository.findBySku("SKU-0239").orElseThrow();
        assertThat(beforeFull.getAvailableQuantity()).isEqualTo(1_000_000);
        var versionBeforeFull = requireNonNull(beforeFull.getVersion());

        var fullReq = new InventoryReserveRequest("SKU-0239", 12, false, "cust-res-1");
        var fullResp = restTemplate.postForEntity(
                INVENTORY_RESERVE, fullReq, InventoryReserveResponse.class);

        assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fullResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_FULL.headerValue());
        var fullBody = requireNonNull(fullResp.getBody());
        assertThat(fullBody.status()).isEqualTo(RESERVED_FULL);
        assertThat(fullBody.reservedQuantity()).isEqualTo(12);
        assertThat(fullBody.remainingAvailable()).isEqualTo(999_988);
        assertThat(fullBody.reservationId()).startsWith("resv-");

        var afterFull = inventoryRepository.findBySku("SKU-0239").orElseThrow();
        assertThat(requireNonNull(afterFull.getVersion())).isGreaterThan(versionBeforeFull);
        assertThat(afterFull.getAvailableQuantity()).isEqualTo(999_988);
    }

    @Test
    void postInventoryReservePartialBranchAllocatesAvailableAndMutatesCounts() {
        var beforePartial = inventoryRepository.findBySku("SKU-0241").orElseThrow();
        assertThat(beforePartial.getAvailableQuantity()).isEqualTo(4);
        assertThat(beforePartial.getReservedQuantity()).isEqualTo(1);

        var partialScarceReq = new InventoryReserveRequest("SKU-0241", 6, true, "cust-res-2");
        var partialScarceResp = restTemplate.postForEntity(
                INVENTORY_RESERVE, partialScarceReq, InventoryReserveResponse.class);

        assertThat(partialScarceResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(partialScarceResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_PARTIAL_ALLOWED.headerValue());
        var partialScarceBody = requireNonNull(partialScarceResp.getBody());
        assertThat(partialScarceBody.status()).isEqualTo(RESERVED_PARTIAL);
        assertThat(partialScarceBody.requestedQuantity()).isEqualTo(6);
        assertThat(partialScarceBody.reservedQuantity()).isEqualTo(4);
        assertThat(partialScarceBody.remainingAvailable()).isZero();

        var afterPartial = inventoryRepository.findBySku("SKU-0241").orElseThrow();
        assertThat(afterPartial.getAvailableQuantity()).isZero();
        assertThat(afterPartial.getReservedQuantity()).isEqualTo(5);
    }

    @Test
    void postInventoryReserveOutOfStockBranchReturns409WhenStockIsZeroEvenWithAllowPartialTrue() {
        var zeroStockReq = new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, true, "cust-res-zero");
        var exhaustedResp = restTemplate.postForEntity(
                INVENTORY_RESERVE, zeroStockReq, ApiErrorResponse.class);

        assertThat(exhaustedResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exhaustedResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_OUT_OF_STOCK.headerValue());
<<<<<<< HEAD
        assertThat(exhaustedResp.getBody()).isNotNull();
        assertThat(exhaustedResp.getBody().branch()).isEqualTo(RESERVE_OUT_OF_STOCK);

        var untouched = inventoryRepository.findBySku(SEED_OUT_OF_STOCK_SKU).orElseThrow();
        assertThat(untouched.getAvailableQuantity()).isZero();
        assertThat(untouched.getReservedQuantity()).isEqualTo(12);
=======
        assertThat(requireNonNull(exhaustedResp.getBody()).branch())
                .isEqualTo(RESERVE_OUT_OF_STOCK);
>>>>>>> efc5740 (Enforce JSpecify nullability and var/mutability rules across store-app main and test sources)
    }

    @Test
    void postInventoryReserveOutOfStockBranchReturns409WithoutMutatingStockWhenPartialDisallowed() {
        var disallowPartialReq = new InventoryReserveRequest("SKU-0242", 10, false, "cust-res-3");
        var conflictResp = restTemplate.postForEntity(
                INVENTORY_RESERVE, disallowPartialReq, ApiErrorResponse.class);
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflictResp.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_OUT_OF_STOCK.headerValue());
        assertThat(inventoryRepository.findBySku("SKU-0242").orElseThrow().getAvailableQuantity())
                .as("Rejected reservation must leave available stock untouched")
                .isEqualTo(4);
    }

    @Test
    void postInventoryReserveEnforcesOptimisticLockingOnConcurrentModification() {
        var staleSnapshot = inventoryRepository.findBySku("SKU-0240").orElseThrow();
        restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest("SKU-0240", 2, false, "cust-concurrent"),
                InventoryReserveResponse.class);
        staleSnapshot.reserveUpTo(1, false, Instant.now());
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(staleSnapshot))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void canonicalQuoteStandardScenarioSelectsQuoteStandardBranch() {
        var stdQuote = restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-101",
                        STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                PriceQuoteResponse.class);

        assertThat(stdQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stdQuote.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_STANDARD.headerValue());
        assertThat(stdQuote.getBody()).isNotNull();
        assertThat(stdQuote.getBody().quotedAt()).isEqualTo(FIXED_TEST_INSTANT);
    }

    @Test
    void canonicalQuoteVipTierScenarioSelectsQuoteVipTierBranch() {
        var vipQuote = restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-vip-202",
                        VIP,
                        null,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class);

        assertThat(vipQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(vipQuote.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_VIP_TIER.headerValue());
    }

    @Test
    void canonicalQuotePromoAppliedScenarioSelectsQuotePromoAppliedBranch() {
        var promoQuote = restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-103",
                        STANDARD,
                        SEED_VALID_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))),
                PriceQuoteResponse.class);

        assertThat(promoQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(promoQuote.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_APPLIED.headerValue());
    }

    @Test
    void canonicalQuoteBulkDiscountScenarioSelectsQuoteBulkDiscountBranch() {
        var bulkQuote = restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-104",
                        STANDARD,
                        null,
                        List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))),
                PriceQuoteResponse.class);

        assertThat(bulkQuote.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bulkQuote.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_BULK_DISCOUNT.headerValue());
    }

    @Test
    void canonicalQuotePromoRejectedScenarioSelectsQuotePromoRejectedBranch() {
        var rejectedQuote = restTemplate.postForEntity(
                PRICING_QUOTE,
                new PriceQuoteRequest(
                        "cust-std-105",
                        STANDARD,
                        SEED_EXPIRED_PROMO_CODE,
                        List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))),
                ApiErrorResponse.class);

        assertThat(rejectedQuote.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(rejectedQuote.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
    }

    @Test
    void canonicalInventoryInStockScenarioSelectsInventoryInStockBranch() {
        var inStock = restTemplate.getForEntity(
                inventoryBySku(SEED_ACTIVE_SKU),
                InventoryStatusResponse.class);

        assertThat(inStock.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inStock.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(INVENTORY_IN_STOCK.headerValue());
    }

    @Test
    void canonicalInventoryLowStockAlertScenarioSelectsInventoryLowStockAlertBranch() {
        var lowStock = restTemplate.getForEntity(
                inventoryBySku(SEED_LOW_STOCK_SKU),
                InventoryStatusResponse.class);

        assertThat(lowStock.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lowStock.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(INVENTORY_LOW_STOCK_ALERT.headerValue());
    }

    @Test
    void canonicalReserveFullScenarioSelectsReserveFullBranch() {
        var reserveFull = restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-0"),
                InventoryReserveResponse.class);

        assertThat(reserveFull.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reserveFull.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_FULL.headerValue());
    }

    @Test
    void canonicalReservePartialAllowedScenarioRationsScarcePoolAcrossRepeatedCalls() {
        for (var i = 0; i < 25; i++) {
            var reservePartial = restTemplate.postForEntity(
                    INVENTORY_RESERVE,
                    new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-" + i),
                    InventoryReserveResponse.class);
            assertThat(reservePartial.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(reservePartial.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(RESERVE_PARTIAL_ALLOWED.headerValue());
        }
    }

    @Test
    void canonicalReserveOutOfStockScenarioSelectsReserveOutOfStockBranch() {
        var reserveOos = restTemplate.postForEntity(
                INVENTORY_RESERVE,
                new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-0"),
                ApiErrorResponse.class);

        assertThat(reserveOos.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(reserveOos.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(RESERVE_OUT_OF_STOCK.headerValue());
    }

    @Test
    void sustainedHighVolumeFullReservationsHitReserveFullBranchWithoutDepletingPool() {
        for (var i = 0; i < 400; i++) {
            var fullResp = restTemplate.postForEntity(
                    INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0238", 1, false, "bench-full-" + i),
                    InventoryReserveResponse.class);
            assertThat(fullResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(fullResp.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(RESERVE_FULL.headerValue());
        }
    }

    @Test
    void sustainedHighVolumePartialReservationsRationFlashPoolWithoutDepletion() {
        for (var i = 0; i < 400; i++) {
            var partialResp = restTemplate.postForEntity(
                    INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0244", 200_000, true, "bench-partial-" + i),
                    InventoryReserveResponse.class);
            assertThat(partialResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(partialResp.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(RESERVE_PARTIAL_ALLOWED.headerValue());
            assertThat(requireNonNull(partialResp.getBody()).reservedQuantity())
                    .isEqualTo(MAX_PARTIAL_RESERVATION_UNITS);
        }

        var afterPartialPool = inventoryRepository.findBySku("SKU-0244").orElseThrow();
        assertThat(afterPartialPool.getAvailableQuantity())
                .isEqualTo(100_000 - (400 * MAX_PARTIAL_RESERVATION_UNITS));
        assertThat(afterPartialPool.getReservedQuantity())
                .isEqualTo(400 * MAX_PARTIAL_RESERVATION_UNITS);
    }

    @Test
    void sustainedHighVolumeOutOfStockReservationsConsistentlyEmit409Conflict() {
        for (var i = 0; i < 250; i++) {
            var oosResp = restTemplate.postForEntity(
                    INVENTORY_RESERVE,
                    new InventoryReserveRequest("SKU-0247", 1, true, "bench-oos-" + i),
                    ApiErrorResponse.class);
            assertThat(oosResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(oosResp.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(RESERVE_OUT_OF_STOCK.headerValue());
        }
    }
}
