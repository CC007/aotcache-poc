package com.example.aotcache.store.service;

import static com.example.aotcache.contract.CustomerTier.PLATINUM;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_BULK_DISCOUNT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_APPLIED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_VIP_TIER;
import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PricingServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-06-15T12:00:00Z");

    private ProductRepository productRepository;
    private PromoCodeRepository promoCodeRepository;
    private PricingService pricingService;

    private ProductEntity fiftyDollarItem;
    private ProductEntity twentyDollarItem;

    @BeforeEach
    void setUp() {
        productRepository = mock(ProductRepository.class);
        promoCodeRepository = mock(PromoCodeRepository.class);
        pricingService = new PricingService(
                productRepository,
                promoCodeRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        fiftyDollarItem = new ProductEntity(
                "prod-1",
                "SKU-FIFTY",
                "Precision Mouse",
                "GAMING",
                "Gaming mouse",
                new BigDecimal("50.00"),
                new BigDecimal("0.200"),
                900,
                true,
                ACTIVE,
                List.of(),
                FIXED_NOW);

        twentyDollarItem = new ProductEntity(
                "prod-2",
                "SKU-TWENTY",
                "USB-C Cable",
                "ACCESSORIES",
                "Braided cable",
                new BigDecimal("20.00"),
                new BigDecimal("0.080"),
                600,
                false,
                ACTIVE,
                List.of(),
                FIXED_NOW);

        when(productRepository.findBySkuIn(Set.of("SKU-FIFTY"))).thenReturn(List.of(fiftyDollarItem));
        when(productRepository.findBySkuIn(Set.of("SKU-TWENTY"))).thenReturn(List.of(twentyDollarItem));
        when(productRepository.findBySkuIn(Set.of("SKU-FIFTY", "SKU-TWENTY")))
                .thenReturn(List.of(fiftyDollarItem, twentyDollarItem));
    }

    @Test
    void standardQuoteAppliesShippingUnderFreeThresholdAndExactTax() {
        var request = new PriceQuoteRequest(
                "cust-std-1",
                STANDARD,
                null,
                List.of(new QuoteItemRequest("SKU-FIFTY", 1)));

        var result = pricingService.calculateQuote(request);

        assertThat(result.branch()).isEqualTo(QUOTE_STANDARD);
        var body = result.body();
        assertThat(body.appliedBranch()).isEqualTo(QUOTE_STANDARD);
        assertThat(body.customerTier()).isEqualTo(STANDARD);
        assertThat(body.appliedPromoCode()).isNull();
        assertThat(body.subtotal()).isEqualByComparingTo("50.00");
        assertThat(body.tierDiscount()).isEqualByComparingTo("0.00");
        assertThat(body.promoDiscount()).isEqualByComparingTo("0.00");
        assertThat(body.bulkDiscountTotal()).isEqualByComparingTo("0.00");
        assertThat(body.shippingFee()).isEqualByComparingTo("7.99");
        assertThat(body.taxAmount()).isEqualByComparingTo("4.00");
        assertThat(body.grandTotal()).isEqualByComparingTo("61.99");
        assertThat(body.quotedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void vipTierAppliesTenPercentLoyaltyDiscountAndFreeShipping() {
        var vipResult = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-vip",
                VIP,
                null,
                List.of(new QuoteItemRequest("SKU-FIFTY", 2))));

        assertThat(vipResult.branch()).isEqualTo(QUOTE_VIP_TIER);
        assertThat(vipResult.body().tierDiscount()).isEqualByComparingTo("10.00");
        assertThat(vipResult.body().shippingFee()).isEqualByComparingTo("0.00");
        assertThat(vipResult.body().taxAmount()).isEqualByComparingTo("7.20");
        assertThat(vipResult.body().grandTotal()).isEqualByComparingTo("97.20");
    }

    @Test
    void platinumTierAppliesFifteenPercentLoyaltyDiscountAndFreeShipping() {
        var platResult = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-plat",
                PLATINUM,
                null,
                List.of(new QuoteItemRequest("SKU-FIFTY", 1))));

        assertThat(platResult.branch()).isEqualTo(QUOTE_VIP_TIER);
        assertThat(platResult.body().tierDiscount()).isEqualByComparingTo("7.50");
        assertThat(platResult.body().shippingFee()).isEqualByComparingTo("0.00");
        assertThat(platResult.body().taxAmount()).isEqualByComparingTo("3.40");
        assertThat(platResult.body().grandTotal()).isEqualByComparingTo("45.90");
    }

    @Test
    void fourUnitsRemainInVipBranchBelowBulkThreshold() {
        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "c1", VIP, null, List.of(new QuoteItemRequest("SKU-TWENTY", 4))));

        assertThat(result.branch()).isEqualTo(QUOTE_VIP_TIER);
        assertThat(result.body().tierDiscount()).isEqualByComparingTo("8.00");
        assertThat(result.body().bulkDiscountTotal()).isEqualByComparingTo("0.00");
        assertThat(result.body().grandTotal()).isEqualByComparingTo("77.76");
    }

    @Test
    void nineUnitsUseFirstBulkTierBelowSecondThreshold() {
        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "c1", STANDARD, null, List.of(new QuoteItemRequest("SKU-TWENTY", 9))));

        assertThat(result.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(result.body().bulkDiscountTotal()).isEqualByComparingTo("14.40");
        assertThat(result.body().grandTotal()).isEqualByComparingTo("178.85");
    }

    @Test
    void standardQuoteHasFreeShippingAtThreshold() {
        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "c1", STANDARD, null, List.of(new QuoteItemRequest("SKU-FIFTY", 2))));

        assertThat(result.branch()).isEqualTo(QUOTE_STANDARD);
        assertThat(result.body().shippingFee()).isEqualByComparingTo("0.00");
        assertThat(result.body().grandTotal()).isEqualByComparingTo("108.00");
    }

    @Test
    void bulkTierOneDiscountAppliesEightPercentAtFiveUnits() {
        var bulkFive = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-bulk-5",
                STANDARD,
                null,
                List.of(new QuoteItemRequest("SKU-TWENTY", 5))));

        assertThat(bulkFive.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(bulkFive.body().bulkDiscountTotal()).isEqualByComparingTo("8.00");
        assertThat(bulkFive.body().shippingFee()).isEqualByComparingTo("7.99");
        assertThat(bulkFive.body().taxAmount()).isEqualByComparingTo("7.36");
        assertThat(bulkFive.body().grandTotal()).isEqualByComparingTo("107.35");
    }

    @Test
    void bulkTierOneDiscountAppliesEightPercentAcrossMultipleLinesMeetingTotalThreshold() {
        var multiLineBulk = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-bulk-multi",
                STANDARD,
                null,
                List.of(
                        new QuoteItemRequest("SKU-FIFTY", 2),
                        new QuoteItemRequest("SKU-TWENTY", 3))));

        assertThat(multiLineBulk.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(multiLineBulk.body().subtotal()).isEqualByComparingTo("160.00");
        assertThat(multiLineBulk.body().bulkDiscountTotal()).isEqualByComparingTo("12.80");
        assertThat(multiLineBulk.body().shippingFee()).isEqualByComparingTo("0.00");
        assertThat(multiLineBulk.body().taxAmount()).isEqualByComparingTo("11.78");
        assertThat(multiLineBulk.body().grandTotal()).isEqualByComparingTo("158.98");
    }

    @Test
    void bulkTierTwoDiscountAppliesTwelvePercentAtTenUnitsAndTakesPrecedenceOverVipTier() {
        var bulkTen = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-bulk-10",
                VIP,
                null,
                List.of(new QuoteItemRequest("SKU-FIFTY", 10))));

        assertThat(bulkTen.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(bulkTen.body().bulkDiscountTotal()).isEqualByComparingTo("60.00");
        assertThat(bulkTen.body().tierDiscount()).isEqualByComparingTo("0.00");
        assertThat(bulkTen.body().taxAmount()).isEqualByComparingTo("35.20");
        assertThat(bulkTen.body().grandTotal()).isEqualByComparingTo("475.20");
    }

    @Test
    void validPromoAppliesDiscountAndTakesPrecedenceOverBulkAndVipTier() {
        var flash15 = new PromoCodeEntity(
                "promo-1",
                "FLASH15",
                "15% off $75+",
                new BigDecimal("15.00"),
                new BigDecimal("0.00"),
                new BigDecimal("75.00"),
                true,
                Instant.parse("2025-01-01T00:00:00Z"),
                Instant.parse("2030-12-31T23:59:59Z"),
                1_000,
                10);
        when(promoCodeRepository.findByCodeIgnoreCase("FLASH15")).thenReturn(Optional.of(flash15));

        var applied = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-promo",
                VIP,
                " flash15 ",
                List.of(new QuoteItemRequest("SKU-TWENTY", 10))));

        assertThat(applied.branch()).isEqualTo(QUOTE_PROMO_APPLIED);
        assertThat(applied.body().appliedPromoCode()).isEqualTo("FLASH15");
        assertThat(applied.body().promoDiscount()).isEqualByComparingTo("30.00");
        assertThat(applied.body().bulkDiscountTotal()).isEqualByComparingTo("0.00");
        assertThat(applied.body().tierDiscount()).isEqualByComparingTo("0.00");
        assertThat(applied.body().grandTotal()).isEqualByComparingTo("183.60");
    }

    @Test
    void promoAppliesAtExactMinimumAndCapsCombinedDiscountAtSubtotal() {
        var promo = new PromoCodeEntity(
                "promo-cap", "CAP", "Capped promotion", new BigDecimal("50.00"),
                new BigDecimal("40.00"), new BigDecimal("50.00"), true,
                Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"), 100, 0);
        when(promoCodeRepository.findByCodeIgnoreCase("CAP")).thenReturn(Optional.of(promo));

        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                " c1 ", STANDARD, " cap ", List.of(new QuoteItemRequest(" SKU-FIFTY ", 1))));

        assertThat(result.branch()).isEqualTo(QUOTE_PROMO_APPLIED);
        assertThat(result.body().customerId()).isEqualTo("c1");
        assertThat(result.body().promoDiscount()).isEqualByComparingTo("50.00");
        assertThat(result.body().grandTotal()).isEqualByComparingTo("7.99");
    }

    @Test
    void promoUnderMinimumSpendEmitsQuotePromoRejected() {
        var flash15 = new PromoCodeEntity(
                "promo-1",
                "FLASH15",
                "15% off $75+",
                new BigDecimal("15.00"),
                new BigDecimal("0.00"),
                new BigDecimal("75.00"),
                true,
                Instant.parse("2025-01-01T00:00:00Z"),
                Instant.parse("2030-12-31T23:59:59Z"),
                1_000,
                10);
        when(promoCodeRepository.findByCodeIgnoreCase("FLASH15")).thenReturn(Optional.of(flash15));

        assertThatThrownBy(() -> pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-promo",
                STANDARD,
                "FLASH15",
                List.of(new QuoteItemRequest("SKU-FIFTY", 1)))))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(QUOTE_PROMO_REJECTED);
                    assertThat(ex.getErrorCode()).isEqualTo("PROMO_MIN_SPEND_NOT_MET");
                });
    }

    @Test
    void unknownPromoEmitsQuotePromoRejected() {
        when(promoCodeRepository.findByCodeIgnoreCase("NOPE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-promo",
                STANDARD,
                "NOPE",
                List.of(new QuoteItemRequest("SKU-FIFTY", 2)))))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(QUOTE_PROMO_REJECTED);
                    assertThat(ex.getErrorCode()).isEqualTo("PROMO_INVALID");
                });
    }

    @Test
    void expiredPromoTakesPrecedenceOverVipAndBulkAndEmitsQuotePromoRejected() {
        var expired99 = new PromoCodeEntity(
                "promo-exp",
                "EXPIRED99",
                "Expired promo",
                new BigDecimal("25.00"),
                new BigDecimal("0.00"),
                new BigDecimal("10.00"),
                true,
                Instant.parse("2023-01-01T00:00:00Z"),
                Instant.parse("2023-12-31T23:59:59Z"),
                1_000,
                100);
        when(promoCodeRepository.findByCodeIgnoreCase("EXPIRED99")).thenReturn(Optional.of(expired99));

        assertThatThrownBy(() -> pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-overlap",
                PLATINUM,
                "EXPIRED99",
                List.of(new QuoteItemRequest("SKU-FIFTY", 10)))))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(QUOTE_PROMO_REJECTED);
                    assertThat(ex.getErrorCode()).isEqualTo("PROMO_EXPIRED");
                });
    }

    @Test
    void inactivePromoEmitsQuotePromoRejected() {
        var inactivePromo = new PromoCodeEntity(
                "promo-off",
                "DISABLED30",
                "Disabled promo",
                new BigDecimal("30.00"),
                new BigDecimal("0.00"),
                new BigDecimal("25.00"),
                false,
                Instant.parse("2025-01-01T00:00:00Z"),
                Instant.parse("2030-12-31T23:59:59Z"),
                1_000,
                0);
        when(promoCodeRepository.findByCodeIgnoreCase("DISABLED30")).thenReturn(Optional.of(inactivePromo));

        assertThatThrownBy(() -> pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-inactive",
                STANDARD,
                "DISABLED30",
                List.of(new QuoteItemRequest("SKU-FIFTY", 2)))))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(QUOTE_PROMO_REJECTED);
                    assertThat(ex.getErrorCode()).isEqualTo("PROMO_INACTIVE");
                });
    }

    @Test
    void maxedOutPromoEmitsQuotePromoRejected() {
        var maxedPromo = new PromoCodeEntity(
                "promo-max",
                "LIMIT10",
                "Maxed promo",
                new BigDecimal("10.00"),
                new BigDecimal("0.00"),
                new BigDecimal("25.00"),
                true,
                Instant.parse("2025-01-01T00:00:00Z"),
                Instant.parse("2030-12-31T23:59:59Z"),
                10,
                10);
        when(promoCodeRepository.findByCodeIgnoreCase("LIMIT10")).thenReturn(Optional.of(maxedPromo));

        assertThatThrownBy(() -> pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-max",
                STANDARD,
                "LIMIT10",
                List.of(new QuoteItemRequest("SKU-FIFTY", 2)))))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(QUOTE_PROMO_REJECTED);
                    assertThat(ex.getErrorCode()).isEqualTo("PROMO_MAX_USES_EXCEEDED");
                });
    }

    @Test
    void roundsFractionalMonetaryBreakdownsDeterministicallyAtScaleTwoHalfUp() {
        var oddPricedItem = new ProductEntity(
                "prod-odd",
                "SKU-ODD",
                "Adapter",
                "ACCESSORIES",
                "Fractional cent test item",
                new BigDecimal("19.99"),
                new BigDecimal("0.050"),
                500,
                false,
                ACTIVE,
                List.of(),
                FIXED_NOW);
        when(productRepository.findBySkuIn(Set.of("SKU-ODD"))).thenReturn(List.of(oddPricedItem));

        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "cust-rounding",
                VIP,
                null,
                List.of(new QuoteItemRequest("SKU-ODD", 3))));

        assertThat(result.branch()).isEqualTo(QUOTE_VIP_TIER);
        var body = result.body();
        assertThat(body.subtotal()).isEqualTo(new BigDecimal("59.97"));
        assertThat(body.tierDiscount()).isEqualTo(new BigDecimal("6.00"));
        assertThat(body.shippingFee()).isEqualTo(new BigDecimal("0.00"));
        assertThat(body.taxAmount()).isEqualTo(new BigDecimal("4.32"));
        assertThat(body.grandTotal()).isEqualTo(new BigDecimal("58.29"));
        assertThat(body.grandTotal().scale()).isEqualTo(2);
    }

    @Test
    void aggregatesFractionalCentPricesBeforeRoundingSubtotal() {
        var fractional = new ProductEntity(
                "prod-fractional", "SKU-FRACTIONAL", "Fractional", "TEST", "Precision fixture",
                new BigDecimal("0.005"), new BigDecimal("0.050"), 1, false, ACTIVE, List.of(), FIXED_NOW);
        when(productRepository.findBySkuIn(Set.of("SKU-FRACTIONAL"))).thenReturn(List.of(fractional));

        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "c1", STANDARD, null,
                List.of(new QuoteItemRequest("SKU-FRACTIONAL", 1), new QuoteItemRequest("SKU-FRACTIONAL", 1))));

        assertThat(result.body().subtotal()).isEqualByComparingTo("0.01");
        assertThat(result.body().grandTotal()).isEqualByComparingTo("8.00");
    }

    @Test
    void defaultsMissingTierToStandardInResponse() {
        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                "c1", null, null, List.of(new QuoteItemRequest("SKU-FIFTY", 1))));

        assertThat(result.branch()).isEqualTo(QUOTE_STANDARD);
        assertThat(result.body().customerTier()).isEqualTo(STANDARD);
    }

    @Test
    void missingProductIsReportedWhenRepositoryReturnsOnlySomeRequestedSkus() {
        when(productRepository.findBySkuIn(Set.of("SKU-FIFTY", "MISSING")))
                .thenReturn(List.of(fiftyDollarItem));
        var request = new PriceQuoteRequest("c1", STANDARD, null,
                List.of(new QuoteItemRequest("SKU-FIFTY", 1), new QuoteItemRequest("MISSING", 1)));

        assertThatThrownBy(() -> pricingService.calculateQuote(request))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(PRODUCT_NOT_FOUND);
                    assertThat(ex.getDetails()).containsEntry("sku", "MISSING");
                });
    }

    @Test
    void rejectsEmptyLineItems() {
        assertThatThrownBy(() -> pricingService.calculateQuote(
                new PriceQuoteRequest("c1", STANDARD, null, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveLineItemQuantity() {
        assertThatThrownBy(() -> pricingService.calculateQuote(
                new PriceQuoteRequest("c1", STANDARD, null, List.of(new QuoteItemRequest("SKU-FIFTY", 0)))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidLineIsReportedBeforeQuantityOverflowOrProductLookup() {
        var request = new PriceQuoteRequest("c1", STANDARD, null,
                List.of(new QuoteItemRequest("SKU-FIFTY", Integer.MAX_VALUE),
                        new QuoteItemRequest("SKU-FIFTY", 1), new QuoteItemRequest(" ", 0)));

        assertThatThrownBy(() -> pricingService.calculateQuote(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Quote line item SKU must not be blank");
        verifyNoInteractions(productRepository, promoCodeRepository);
    }

    @Test
    void invalidQuantityReportsNormalizedSkuBeforeProductLookup() {
        var request = new PriceQuoteRequest("c1", STANDARD, null,
                List.of(new QuoteItemRequest(" SKU-FIFTY ", 0)));

        assertThatThrownBy(() -> pricingService.calculateQuote(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Quote line item quantity must be positive for SKU 'SKU-FIFTY'");
        verifyNoInteractions(productRepository, promoCodeRepository);
    }

    @Test
    void duplicateNormalizedSkusShareLookupButRemainSeparateLines() {
        var request = new PriceQuoteRequest("c1", STANDARD, null,
                List.of(new QuoteItemRequest(" SKU-FIFTY ", 1), new QuoteItemRequest("SKU-FIFTY", 2)));

        var result = pricingService.calculateQuote(request);

        assertThat(result.body().lines()).hasSize(2);
        assertThat(result.body().lines().get(0).lineSubtotal()).isEqualByComparingTo("50.00");
        assertThat(result.body().lines().get(1).lineSubtotal()).isEqualByComparingTo("100.00");
        assertThat(result.body().subtotal()).isEqualByComparingTo("150.00");
        verify(productRepository).findBySkuIn(Set.of("SKU-FIFTY"));
    }

    @Test
    void blankOptionalValuesAreAbsentAndSkuIsTrimmed() {
        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                " \t ", STANDARD, "  ", List.of(new QuoteItemRequest(" SKU-FIFTY ", 1))));

        assertThat(result.branch()).isEqualTo(QUOTE_STANDARD);
        assertThat(result.body().customerId()).isNull();
        assertThat(result.body().appliedPromoCode()).isNull();
        assertThat(result.body().lines().get(0).sku()).isEqualTo("SKU-FIFTY");
        verifyNoInteractions(promoCodeRepository);
    }

    @Test
    void duplicateSkuQuantitiesReachBulkThresholdAndRetainPerLineRounding() {
        var fractional = new ProductEntity(
                "prod-fractional", "SKU-FRACTIONAL", "Fractional", "TEST", "Precision fixture",
                new BigDecimal("0.065"), new BigDecimal("0.050"), 1, false, ACTIVE, List.of(), FIXED_NOW);
        when(productRepository.findBySkuIn(Set.of("SKU-FRACTIONAL"))).thenReturn(List.of(fractional));

        var result = pricingService.calculateQuote(new PriceQuoteRequest(
                " c1 ", STANDARD, null,
                List.of(new QuoteItemRequest(" SKU-FRACTIONAL ", 2), new QuoteItemRequest("SKU-FRACTIONAL", 3))));

        assertThat(result.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(result.body().customerId()).isEqualTo("c1");
        assertThat(result.body().subtotal()).isEqualByComparingTo("0.33");
        assertThat(result.body().lines()).hasSize(2);
        assertThat(result.body().lines().get(0).lineSubtotal()).isEqualByComparingTo("0.13");
        assertThat(result.body().lines().get(1).lineSubtotal()).isEqualByComparingTo("0.20");
        assertThat(result.body().lines().get(0).bulkDiscount()).isEqualByComparingTo("0.01");
        assertThat(result.body().lines().get(1).bulkDiscount()).isEqualByComparingTo("0.02");
        assertThat(result.body().bulkDiscountTotal()).isEqualByComparingTo("0.03");
        verify(productRepository).findBySkuIn(Set.of("SKU-FRACTIONAL"));
    }

    @Test
    void rejectsTotalQuantityAboveIntegerMaximum() {
        var request = new PriceQuoteRequest(
                "c1", STANDARD, null,
                List.of(new QuoteItemRequest("SKU-FIFTY", Integer.MAX_VALUE),
                        new QuoteItemRequest("SKU-FIFTY", 1)));

        assertThatThrownBy(() -> pricingService.calculateQuote(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Total quote quantity exceeds the maximum supported value");
    }

    @Test
    void acceptsTotalQuantityAtIntegerMaximum() {
        var request = new PriceQuoteRequest(
                "c1", STANDARD, null,
                List.of(new QuoteItemRequest("SKU-FIFTY", Integer.MAX_VALUE - 1),
                        new QuoteItemRequest("SKU-FIFTY", 1)));

        var result = pricingService.calculateQuote(request);

        assertThat(result.branch()).isEqualTo(QUOTE_BULK_DISCOUNT);
        assertThat(result.body().subtotal()).isEqualByComparingTo("107374182350.00");
    }

    @Test
    void rejectsDiscontinuedProductInQuoteRequest() {
        var discontinued = new ProductEntity(
                "prod-disc",
                "SKU-DISC",
                "Old Item",
                "GAMING",
                "Discontinued",
                new BigDecimal("30.00"),
                new BigDecimal("0.100"),
                150,
                false,
                DISCONTINUED,
                List.of("SKU-FIFTY"),
                FIXED_NOW);
        when(productRepository.findBySkuIn(Set.of("SKU-DISC"))).thenReturn(List.of(discontinued));

        assertThatThrownBy(() -> pricingService.calculateQuote(
                new PriceQuoteRequest("c1", STANDARD, null, List.of(new QuoteItemRequest("SKU-DISC", 1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Discontinued SKU");
    }
}
