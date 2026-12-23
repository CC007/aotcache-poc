package com.example.aotcache.store.service;

import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_BULK_DISCOUNT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_APPLIED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_VIP_TIER;
import static com.example.aotcache.store.domain.CustomerTier.PLATINUM;
import static com.example.aotcache.store.domain.CustomerTier.STANDARD;
import static com.example.aotcache.store.domain.CustomerTier.VIP;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.store.domain.CustomerTier;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.example.aotcache.store.web.BranchResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dynamic pricing quote engine evaluating cart line items against {@link ProductRepository}
 * and {@link PromoCodeRepository} across all 5 deterministic {@link ExecutionBranch} paths.
 *
 * <h3>Deterministic Branch Precedence (aligned with {@code PricingQuoteScenarioTemplate})</h3>
 * <p>When a quote request matches multiple discount conditions (e.g., VIP loyalty tier, promo code,
 * and bulk quantity break simultaneously), branches are evaluated in strict deterministic order so
 * {@code QuoteStandardScenario}, {@code QuoteVipTierScenario}, {@code QuotePromoAppliedScenario},
 * {@code QuoteBulkDiscountScenario}, and {@code QuotePromoRejectedScenario} map 1-to-1 to their
 * expected {@link ExecutionBranch}:
 * <ol>
 *   <li>{@link ExecutionBranch#QUOTE_PROMO_REJECTED} ({@code 422 Unprocessable Entity}) — non-blank
 *       {@code promoCode} that is unknown, inactive, outside its validity window, over redemption
 *       limit, or below {@code minimumSpend}.</li>
 *   <li>{@link ExecutionBranch#QUOTE_PROMO_APPLIED} ({@code 200 OK}) — non-blank {@code promoCode}
 *       passing all validity and minimum-spend checks.</li>
 *   <li>{@link ExecutionBranch#QUOTE_BULK_DISCOUNT} ({@code 200 OK}) — no promo code, and total
 *       or single-line units meet the bulk threshold ({@value #BULK_TIER_ONE_QUANTITY}+ units: 8%,
 *       {@value #BULK_TIER_TWO_QUANTITY}+ units: 12%).</li>
 *   <li>{@link ExecutionBranch#QUOTE_VIP_TIER} ({@code 200 OK}) — no promo code, non-bulk quantity,
 *       and {@code customerTier} is {@link CustomerTier#VIP} (10%) or {@link CustomerTier#PLATINUM}
 *       (15%) with complimentary shipping.</li>
 *   <li>{@link ExecutionBranch#QUOTE_STANDARD} ({@code 200 OK}) — baseline standard quote with
 *       regular shipping ({@code $0.00} at {@code >= $100.00}, otherwise {@code $7.99}) and 8% tax.</li>
 * </ol>
 */
@Service
@Transactional(readOnly = true)
public class PricingService {

    public static final String CURRENCY_USD = "USD";
    public static final int BULK_TIER_ONE_QUANTITY = 5;
    public static final int BULK_TIER_TWO_QUANTITY = 10;

    public static final BigDecimal BULK_TIER_ONE_RATE = new BigDecimal("0.08");
    public static final BigDecimal BULK_TIER_TWO_RATE = new BigDecimal("0.12");
    public static final BigDecimal VIP_DISCOUNT_RATE = new BigDecimal("0.10");
    public static final BigDecimal PLATINUM_DISCOUNT_RATE = new BigDecimal("0.15");
    public static final BigDecimal TAX_RATE = new BigDecimal("0.08");
    public static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("100.00");
    public static final BigDecimal STANDARD_SHIPPING_FEE = new BigDecimal("7.99");
    public static final BigDecimal ZERO = new BigDecimal("0.00");

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final ProductRepository productRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final Clock clock;

    public PricingService(
            ProductRepository productRepository,
            PromoCodeRepository promoCodeRepository,
            Clock clock) {
        this.productRepository = requireNonNull(productRepository, "productRepository");
        this.promoCodeRepository = requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.clock = requireNonNull(clock, "clock");
    }

    public BranchResult<PriceQuoteResponse> calculateQuote(PriceQuoteRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Quote request payload must not be null");
        }
        var requestedItems = request.items();
        if (requestedItems == null || requestedItems.isEmpty()) {
            throw new IllegalArgumentException("Quote request must contain at least one item");
        }

        var normalizedLines = new ArrayList<NormalizedLine>(requestedItems.size());
        var distinctSkus = new ArrayList<String>(requestedItems.size());
        var totalQuantity = 0;
        var maxLineQuantity = 0;

        for (var item : requestedItems) {
            if (item == null) {
                throw new IllegalArgumentException("Quote line item must not be null");
            }
            var sku = normalizeOptional(item.sku()).orElseThrow(
                    () -> new IllegalArgumentException("Quote line item SKU must not be blank"));
            if (item.quantity() <= 0) {
                throw new IllegalArgumentException("Quote line item quantity must be positive for SKU '" + sku + "'");
            }
            if (item.quantity() > Integer.MAX_VALUE - totalQuantity) {
                throw new IllegalArgumentException("Total quote quantity exceeds the maximum supported value");
            }
            normalizedLines.add(new NormalizedLine(sku, item.quantity()));
            if (!distinctSkus.contains(sku)) {
                distinctSkus.add(sku);
            }
            totalQuantity += item.quantity();
            maxLineQuantity = Math.max(maxLineQuantity, item.quantity());
        }

        var productsBySku = productRepository.findBySkuIn(distinctSkus).stream()
                .collect(Collectors.toMap(ProductEntity::getSku, Function.identity(), (a, b) -> a));

        for (var sku : distinctSkus) {
            var product = productsBySku.get(sku);
            if (product == null) {
                throw new BranchBusinessException(
                        PRODUCT_NOT_FOUND,
                        "PRODUCT_NOT_FOUND",
                        "Product with SKU '" + sku + "' was not found",
                        Map.of("sku", sku));
            }
            if (product.getStatus() == DISCONTINUED) {
                throw new IllegalArgumentException("Discontinued SKU '" + sku + "' cannot be quoted");
            }
        }

        var subtotal = ZERO;
        for (var line : normalizedLines) {
            var product = requireNonNull(productsBySku.get(line.sku()));
            var lineSubtotal = scaleMoney(product.getUnitPrice().multiply(BigDecimal.valueOf(line.quantity())));
            subtotal = subtotal.add(lineSubtotal);
        }
        subtotal = scaleMoney(subtotal);

        var now = Instant.now(clock);
        var domainTier = toDomainCustomerTier(request.customerTier());
        var wireTier = toWireCustomerTier(domainTier);
        var normalizedCustomerId = normalizeOptional(request.customerId()).orElse(null);
        var normalizedPromoCode = normalizeOptional(request.promoCode()).orElse(null);

        // Precedence (1) & (2): Explicit promo code evaluation -> QUOTE_PROMO_REJECTED (422) or QUOTE_PROMO_APPLIED (200)
        if (normalizedPromoCode != null) {
            var promo = validateAndResolvePromo(normalizedPromoCode, subtotal, now);
            var lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
            var promoDiscount = computePromoDiscount(promo, subtotal);
            var discountedSubtotal = scaleMoney(subtotal.subtract(promoDiscount));
            var shippingFee = computeShippingFee(domainTier, discountedSubtotal);
            var taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            var grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            var response = new PriceQuoteResponse(
                    normalizedCustomerId,
                    wireTier,
                    promo.getCode(),
                    QUOTE_PROMO_APPLIED,
                    lines,
                    subtotal,
                    ZERO,
                    promoDiscount,
                    ZERO,
                    shippingFee,
                    taxAmount,
                    grandTotal,
                    CURRENCY_USD,
                    now);
            return BranchResult.of(QUOTE_PROMO_APPLIED, response);
        }

        // Precedence (3): Multi-unit bulk quantity break -> QUOTE_BULK_DISCOUNT (200)
        var effectiveBulkUnits = Math.max(totalQuantity, maxLineQuantity);
        if (effectiveBulkUnits >= BULK_TIER_ONE_QUANTITY) {
            var bulkRate = effectiveBulkUnits >= BULK_TIER_TWO_QUANTITY ? BULK_TIER_TWO_RATE : BULK_TIER_ONE_RATE;
            var lines = buildLineBreakdowns(normalizedLines, productsBySku, bulkRate);
            var bulkDiscountTotal = scaleMoney(lines.stream()
                    .map(QuoteLineBreakdown::bulkDiscount)
                    .reduce(ZERO, BigDecimal::add));

            var discountedSubtotal = scaleMoney(subtotal.subtract(bulkDiscountTotal));
            var shippingFee = computeShippingFee(domainTier, discountedSubtotal);
            var taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            var grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            var response = new PriceQuoteResponse(
                    normalizedCustomerId,
                    wireTier,
                    null,
                    QUOTE_BULK_DISCOUNT,
                    lines,
                    subtotal,
                    ZERO,
                    ZERO,
                    bulkDiscountTotal,
                    shippingFee,
                    taxAmount,
                    grandTotal,
                    CURRENCY_USD,
                    now);
            return BranchResult.of(QUOTE_BULK_DISCOUNT, response);
        }

        // Precedence (4): VIP / PLATINUM loyalty tier discount -> QUOTE_VIP_TIER (200)
        if (domainTier.isVipOrHigher()) {
            var lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
            var tierRate = domainTier == PLATINUM ? PLATINUM_DISCOUNT_RATE : VIP_DISCOUNT_RATE;
            var tierDiscount = scaleMoney(subtotal.multiply(tierRate));
            var discountedSubtotal = scaleMoney(subtotal.subtract(tierDiscount));
            var shippingFee = ZERO;
            var taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            var grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            var response = new PriceQuoteResponse(
                    normalizedCustomerId,
                    wireTier,
                    null,
                    QUOTE_VIP_TIER,
                    lines,
                    subtotal,
                    tierDiscount,
                    ZERO,
                    ZERO,
                    shippingFee,
                    taxAmount,
                    grandTotal,
                    CURRENCY_USD,
                    now);
            return BranchResult.of(QUOTE_VIP_TIER, response);
        }

        // Precedence (5): Standard customer tier baseline quote -> QUOTE_STANDARD (200)
        var lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
        var shippingFee = computeShippingFee(domainTier, subtotal);
        var taxAmount = scaleMoney(subtotal.multiply(TAX_RATE));
        var grandTotal = scaleMoney(subtotal.add(shippingFee).add(taxAmount));

        var response = new PriceQuoteResponse(
                normalizedCustomerId,
                wireTier,
                null,
                QUOTE_STANDARD,
                lines,
                subtotal,
                ZERO,
                ZERO,
                ZERO,
                shippingFee,
                taxAmount,
                grandTotal,
                CURRENCY_USD,
                now);
        return BranchResult.of(QUOTE_STANDARD, response);
    }

    private PromoCodeEntity validateAndResolvePromo(String rawCode, BigDecimal subtotal, Instant now) {
        var upperCode = rawCode.toUpperCase(Locale.ROOT);
        var promo = promoCodeRepository.findByCodeIgnoreCase(upperCode)
                .orElseThrow(() -> new BranchBusinessException(
                        QUOTE_PROMO_REJECTED,
                        "PROMO_INVALID",
                        "Promo code '" + upperCode + "' is not recognized",
                        Map.of("promoCode", upperCode)));

        if (!promo.isActive()) {
            throw new BranchBusinessException(
                    QUOTE_PROMO_REJECTED,
                    "PROMO_INACTIVE",
                    "Promo code '" + promo.getCode() + "' is no longer active",
                    Map.of("promoCode", promo.getCode()));
        }

        if (now.isBefore(promo.getStartsAt()) || now.isAfter(promo.getExpiresAt())) {
            throw new BranchBusinessException(
                    QUOTE_PROMO_REJECTED,
                    "PROMO_EXPIRED",
                    "Promo code '" + promo.getCode() + "' is outside its active validity window",
                    Map.of(
                            "promoCode", promo.getCode(),
                            "expiresAt", promo.getExpiresAt().toString()));
        }

        if (promo.getMaxUses() != null && promo.getCurrentUses() >= promo.getMaxUses()) {
            throw new BranchBusinessException(
                    QUOTE_PROMO_REJECTED,
                    "PROMO_MAX_USES_EXCEEDED",
                    "Promo code '" + promo.getCode() + "' has reached its redemption limit",
                    Map.of("promoCode", promo.getCode()));
        }

        if (subtotal.compareTo(promo.getMinimumSpend()) < 0) {
            var details = new LinkedHashMap<String, String>();
            details.put("promoCode", promo.getCode());
            details.put("minimumSpend", promo.getMinimumSpend().toPlainString());
            details.put("subtotal", subtotal.toPlainString());
            throw new BranchBusinessException(
                    QUOTE_PROMO_REJECTED,
                    "PROMO_MIN_SPEND_NOT_MET",
                    "Order subtotal $" + subtotal.toPlainString()
                            + " does not meet minimum spend $" + promo.getMinimumSpend().toPlainString()
                            + " for promo code '" + promo.getCode() + "'",
                    details);
        }

        return promo;
    }

    private static BigDecimal computePromoDiscount(PromoCodeEntity promo, BigDecimal subtotal) {
        var percentDiscount = ZERO;
        if (promo.getDiscountPercent() != null && promo.getDiscountPercent().signum() > 0) {
            percentDiscount = scaleMoney(
                    subtotal.multiply(promo.getDiscountPercent()).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP));
        }
        var flatDiscount = promo.getFlatDiscountAmount() != null ? scaleMoney(promo.getFlatDiscountAmount()) : ZERO;
        var combined = scaleMoney(percentDiscount.add(flatDiscount));
        return combined.compareTo(subtotal) > 0 ? subtotal : combined;
    }

    private static List<QuoteLineBreakdown> buildLineBreakdowns(
            List<NormalizedLine> normalizedLines,
            Map<String, ProductEntity> productsBySku,
            BigDecimal bulkRate) {
        var breakdowns = new ArrayList<QuoteLineBreakdown>(normalizedLines.size());
        var applyBulk = bulkRate.signum() > 0;
        for (var line : normalizedLines) {
            var product = requireNonNull(productsBySku.get(line.sku()));
            var unitPrice = scaleMoney(product.getUnitPrice());
            var lineSubtotal = scaleMoney(unitPrice.multiply(BigDecimal.valueOf(line.quantity())));
            var bulkDiscount = applyBulk ? scaleMoney(lineSubtotal.multiply(bulkRate)) : ZERO;
            var lineTotal = scaleMoney(lineSubtotal.subtract(bulkDiscount));
            breakdowns.add(new QuoteLineBreakdown(
                    product.getSku(),
                    product.getName(),
                    line.quantity(),
                    unitPrice,
                    lineSubtotal,
                    bulkDiscount,
                    lineTotal));
        }
        return breakdowns;
    }

    private static BigDecimal computeShippingFee(CustomerTier customerTier, BigDecimal netMerchandiseSubtotal) {
        if (customerTier.isVipOrHigher()) {
            return ZERO;
        }
        if (netMerchandiseSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0) {
            return ZERO;
        }
        return STANDARD_SHIPPING_FEE;
    }

    private static CustomerTier toDomainCustomerTier(com.example.aotcache.contract.CustomerTier wireTier) {
        if (wireTier == null) {
            return STANDARD;
        }
        return switch (wireTier) {
            case STANDARD -> STANDARD;
            case VIP -> VIP;
            case PLATINUM -> PLATINUM;
        };
    }

    private static com.example.aotcache.contract.CustomerTier toWireCustomerTier(CustomerTier domainTier) {
        return switch (domainTier) {
            case STANDARD -> com.example.aotcache.contract.CustomerTier.STANDARD;
            case VIP -> com.example.aotcache.contract.CustomerTier.VIP;
            case PLATINUM -> com.example.aotcache.contract.CustomerTier.PLATINUM;
        };
    }

    private static BigDecimal scaleMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Optional<String> normalizeOptional(String value) {
        return Optional.ofNullable(value)
                .map(String::trim)
                .filter(not(String::isEmpty));
    }

    private record NormalizedLine(String sku, int quantity) {
    }
}
