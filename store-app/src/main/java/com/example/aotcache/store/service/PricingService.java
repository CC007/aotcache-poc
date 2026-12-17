package com.example.aotcache.store.service;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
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
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dynamic pricing quote engine evaluating cart line items against {@link ProductRepository}
 * and {@link PromoCodeRepository} across all 5 deterministic {@link ExecutionBranch} paths.
 *
 * <h3>Deterministic Branch Precedence (aligned with {@code BranchScenarioTemplate})</h3>
 * <p>When a quote request matches multiple discount conditions (e.g., VIP loyalty tier, promo code,
 * and bulk quantity break simultaneously), branches are evaluated in strict deterministic order:
 * <ol>
 *   <li>{@link ExecutionBranch#QUOTE_PROMO_REJECTED} ({@code 422 Unprocessable Entity}) — non-blank
 *       {@code promoCode} that is unknown, inactive, outside its validity window, over redemption
 *       limit, or below {@code minimumSpend}.</li>
 *   <li>{@link ExecutionBranch#QUOTE_PROMO_APPLIED} ({@code 200 OK}) — non-blank {@code promoCode}
 *       passing all validity and minimum-spend checks.</li>
 *   <li>{@link ExecutionBranch#QUOTE_BULK_DISCOUNT} ({@code 200 OK}) — no promo code, and cart
 *       {@code totalQuantity >= 5} ({@value #BULK_TIER_ONE_QUANTITY}+ units: 8%,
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

    @Autowired
    public PricingService(ProductRepository productRepository, PromoCodeRepository promoCodeRepository) {
        this(productRepository, promoCodeRepository, Clock.systemUTC());
    }

    public PricingService(
            ProductRepository productRepository,
            PromoCodeRepository promoCodeRepository,
            Clock clock) {
        this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
        this.promoCodeRepository = Objects.requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public BranchResult<PriceQuoteResponse> calculateQuote(PriceQuoteRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Quote request payload must not be null");
        }
        List<QuoteItemRequest> requestedItems = request.items();
        if (requestedItems == null || requestedItems.isEmpty()) {
            throw new IllegalArgumentException("Quote request must contain at least one item");
        }

        List<NormalizedLine> normalizedLines = new ArrayList<>(requestedItems.size());
        List<String> distinctSkus = new ArrayList<>(requestedItems.size());
        int totalQuantity = 0;

        for (QuoteItemRequest item : requestedItems) {
            if (item == null) {
                throw new IllegalArgumentException("Quote line item must not be null");
            }
            String sku = normalizeOptional(item.sku());
            if (sku == null) {
                throw new IllegalArgumentException("Quote line item SKU must not be blank");
            }
            if (item.quantity() <= 0) {
                throw new IllegalArgumentException("Quote line item quantity must be positive for SKU '" + sku + "'");
            }
            normalizedLines.add(new NormalizedLine(sku, item.quantity()));
            if (!distinctSkus.contains(sku)) {
                distinctSkus.add(sku);
            }
            totalQuantity = Math.addExact(totalQuantity, item.quantity());
        }

        Map<String, ProductEntity> productsBySku = productRepository.findBySkuIn(distinctSkus).stream()
                .collect(Collectors.toMap(ProductEntity::getSku, Function.identity(), (a, b) -> a));

        for (String sku : distinctSkus) {
            ProductEntity product = productsBySku.get(sku);
            if (product == null) {
                throw new BranchBusinessException(
                        ExecutionBranch.PRODUCT_NOT_FOUND,
                        "PRODUCT_NOT_FOUND",
                        "Product with SKU '" + sku + "' was not found",
                        Map.of("sku", sku));
            }
            if (product.getStatus() == ProductStatus.DISCONTINUED) {
                throw new IllegalArgumentException("Discontinued SKU '" + sku + "' cannot be quoted");
            }
        }

        BigDecimal subtotal = ZERO;
        for (NormalizedLine line : normalizedLines) {
            ProductEntity product = productsBySku.get(line.sku());
            BigDecimal lineSubtotal = scaleMoney(product.getBasePrice().multiply(BigDecimal.valueOf(line.quantity())));
            subtotal = subtotal.add(lineSubtotal);
        }
        subtotal = scaleMoney(subtotal);

        Instant now = Instant.now(clock);
        CustomerTier resolvedTier = request.customerTier() != null ? request.customerTier() : CustomerTier.STANDARD;
        String normalizedPromoCode = normalizeOptional(request.promoCode());

        // Precedence (1) & (2): Explicit promo code evaluation -> QUOTE_PROMO_REJECTED (422) or QUOTE_PROMO_APPLIED (200)
        if (normalizedPromoCode != null) {
            PromoCodeEntity promo = validateAndResolvePromo(normalizedPromoCode, subtotal, now);
            List<QuoteLineBreakdown> lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
            BigDecimal promoDiscount = computePromoDiscount(promo, subtotal);
            BigDecimal discountedSubtotal = scaleMoney(subtotal.subtract(promoDiscount));
            BigDecimal shippingFee = computeShippingFee(resolvedTier, discountedSubtotal);
            BigDecimal taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            BigDecimal grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            PriceQuoteResponse response = new PriceQuoteResponse(
                    normalizeOptional(request.customerId()),
                    resolvedTier,
                    promo.getCode(),
                    ExecutionBranch.QUOTE_PROMO_APPLIED,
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
            return BranchResult.of(ExecutionBranch.QUOTE_PROMO_APPLIED, response);
        }

        // Precedence (3): Multi-unit bulk quantity break -> QUOTE_BULK_DISCOUNT (200)
        if (totalQuantity >= BULK_TIER_ONE_QUANTITY) {
            BigDecimal bulkRate = totalQuantity >= BULK_TIER_TWO_QUANTITY ? BULK_TIER_TWO_RATE : BULK_TIER_ONE_RATE;
            List<QuoteLineBreakdown> lines = buildLineBreakdowns(normalizedLines, productsBySku, bulkRate);
            BigDecimal bulkDiscountTotal = lines.stream()
                    .map(QuoteLineBreakdown::bulkDiscount)
                    .reduce(ZERO, BigDecimal::add);
            bulkDiscountTotal = scaleMoney(bulkDiscountTotal);

            BigDecimal discountedSubtotal = scaleMoney(subtotal.subtract(bulkDiscountTotal));
            BigDecimal shippingFee = computeShippingFee(resolvedTier, discountedSubtotal);
            BigDecimal taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            BigDecimal grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            PriceQuoteResponse response = new PriceQuoteResponse(
                    normalizeOptional(request.customerId()),
                    resolvedTier,
                    null,
                    ExecutionBranch.QUOTE_BULK_DISCOUNT,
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
            return BranchResult.of(ExecutionBranch.QUOTE_BULK_DISCOUNT, response);
        }

        // Precedence (4): VIP / PLATINUM loyalty tier discount -> QUOTE_VIP_TIER (200)
        if (resolvedTier.isVipOrHigher()) {
            List<QuoteLineBreakdown> lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
            BigDecimal tierRate = resolvedTier == CustomerTier.PLATINUM ? PLATINUM_DISCOUNT_RATE : VIP_DISCOUNT_RATE;
            BigDecimal tierDiscount = scaleMoney(subtotal.multiply(tierRate));
            BigDecimal discountedSubtotal = scaleMoney(subtotal.subtract(tierDiscount));
            BigDecimal shippingFee = ZERO;
            BigDecimal taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
            BigDecimal grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));

            PriceQuoteResponse response = new PriceQuoteResponse(
                    normalizeOptional(request.customerId()),
                    resolvedTier,
                    null,
                    ExecutionBranch.QUOTE_VIP_TIER,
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
            return BranchResult.of(ExecutionBranch.QUOTE_VIP_TIER, response);
        }

        // Precedence (5): Standard customer tier baseline quote -> QUOTE_STANDARD (200)
        List<QuoteLineBreakdown> lines = buildLineBreakdowns(normalizedLines, productsBySku, ZERO);
        BigDecimal shippingFee = computeShippingFee(resolvedTier, subtotal);
        BigDecimal taxAmount = scaleMoney(subtotal.multiply(TAX_RATE));
        BigDecimal grandTotal = scaleMoney(subtotal.add(shippingFee).add(taxAmount));

        PriceQuoteResponse response = new PriceQuoteResponse(
                normalizeOptional(request.customerId()),
                resolvedTier,
                null,
                ExecutionBranch.QUOTE_STANDARD,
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
        return BranchResult.of(ExecutionBranch.QUOTE_STANDARD, response);
    }

    private PromoCodeEntity validateAndResolvePromo(String rawCode, BigDecimal subtotal, Instant now) {
        String upperCode = rawCode.toUpperCase(Locale.ROOT);
        PromoCodeEntity promo = promoCodeRepository.findByCodeIgnoreCase(upperCode)
                .orElseThrow(() -> new BranchBusinessException(
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        "PROMO_INVALID",
                        "Promo code '" + upperCode + "' is not recognized",
                        Map.of("promoCode", upperCode)));

        if (!promo.isActive()) {
            throw new BranchBusinessException(
                    ExecutionBranch.QUOTE_PROMO_REJECTED,
                    "PROMO_INACTIVE",
                    "Promo code '" + promo.getCode() + "' is no longer active",
                    Map.of("promoCode", promo.getCode()));
        }

        if (now.isBefore(promo.getStartsAt()) || now.isAfter(promo.getExpiresAt())) {
            throw new BranchBusinessException(
                    ExecutionBranch.QUOTE_PROMO_REJECTED,
                    "PROMO_EXPIRED",
                    "Promo code '" + promo.getCode() + "' is outside its active validity window",
                    Map.of(
                            "promoCode", promo.getCode(),
                            "expiresAt", promo.getExpiresAt().toString()));
        }

        if (promo.getMaxUses() != null && promo.getCurrentUses() >= promo.getMaxUses()) {
            throw new BranchBusinessException(
                    ExecutionBranch.QUOTE_PROMO_REJECTED,
                    "PROMO_MAX_USES_EXCEEDED",
                    "Promo code '" + promo.getCode() + "' has reached its redemption limit",
                    Map.of("promoCode", promo.getCode()));
        }

        if (subtotal.compareTo(promo.getMinimumSpend()) < 0) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("promoCode", promo.getCode());
            details.put("minimumSpend", promo.getMinimumSpend().toPlainString());
            details.put("subtotal", subtotal.toPlainString());
            throw new BranchBusinessException(
                    ExecutionBranch.QUOTE_PROMO_REJECTED,
                    "PROMO_MIN_SPEND_NOT_MET",
                    "Order subtotal $" + subtotal.toPlainString()
                            + " does not meet minimum spend $" + promo.getMinimumSpend().toPlainString()
                            + " for promo code '" + promo.getCode() + "'",
                    details);
        }

        return promo;
    }

    private static BigDecimal computePromoDiscount(PromoCodeEntity promo, BigDecimal subtotal) {
        BigDecimal percentDiscount = ZERO;
        if (promo.getDiscountPercent() != null && promo.getDiscountPercent().signum() > 0) {
            percentDiscount = scaleMoney(
                    subtotal.multiply(promo.getDiscountPercent()).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP));
        }
        BigDecimal flatDiscount = promo.getFlatDiscountAmount() != null ? scaleMoney(promo.getFlatDiscountAmount()) : ZERO;
        BigDecimal combined = scaleMoney(percentDiscount.add(flatDiscount));
        return combined.compareTo(subtotal) > 0 ? subtotal : combined;
    }

    private static List<QuoteLineBreakdown> buildLineBreakdowns(
            List<NormalizedLine> normalizedLines,
            Map<String, ProductEntity> productsBySku,
            BigDecimal bulkRate) {
        List<QuoteLineBreakdown> breakdowns = new ArrayList<>(normalizedLines.size());
        boolean applyBulk = bulkRate.signum() > 0;
        for (NormalizedLine line : normalizedLines) {
            ProductEntity product = productsBySku.get(line.sku());
            BigDecimal unitPrice = scaleMoney(product.getBasePrice());
            BigDecimal lineSubtotal = scaleMoney(unitPrice.multiply(BigDecimal.valueOf(line.quantity())));
            BigDecimal bulkDiscount = applyBulk ? scaleMoney(lineSubtotal.multiply(bulkRate)) : ZERO;
            BigDecimal lineTotal = scaleMoney(lineSubtotal.subtract(bulkDiscount));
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

    private static BigDecimal scaleMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record NormalizedLine(String sku, int quantity) {
    }
}
