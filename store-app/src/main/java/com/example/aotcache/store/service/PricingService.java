package com.example.aotcache.store.service;

import com.example.aotcache.store.contract.CustomerTier;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.PricingQuoteRequest;
import com.example.aotcache.store.contract.PricingQuoteResponse;
import com.example.aotcache.store.contract.PricingQuoteResponse.PricedLineItemResponse;
import com.example.aotcache.store.contract.QuoteLineItemRequest;
import com.example.aotcache.store.persistence.ProductEntity;
import com.example.aotcache.store.persistence.ProductRepository;
import com.example.aotcache.store.persistence.PromoCodeEntity;
import com.example.aotcache.store.persistence.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PricingService {

    private static final BigDecimal TAX_RATE = new BigDecimal("0.08");
    private static final BigDecimal STANDARD_SHIPPING = new BigDecimal("7.99");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("120.00");
    private static final BigDecimal VIP_DISCOUNT_RATE = new BigDecimal("0.12");
    private static final BigDecimal PLATINUM_DISCOUNT_RATE = new BigDecimal("0.18");
    private static final BigDecimal BULK_DISCOUNT_RATE = new BigDecimal("0.08");
    private static final int BULK_QUANTITY_THRESHOLD = 5;

    private final ProductRepository productRepository;
    private final PromoCodeRepository promoCodeRepository;

    public PricingService(ProductRepository productRepository, PromoCodeRepository promoCodeRepository) {
        this.productRepository = productRepository;
        this.promoCodeRepository = promoCodeRepository;
    }

    @Transactional(readOnly = true)
    public BranchOutcome<PricingQuoteResponse> calculateQuote(PricingQuoteRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("Pricing quote request must contain at least one item");
        }

        CustomerTier tier = CustomerTier.fromValue(request.customerTier());
        List<PricedLineItemResponse> lines = new ArrayList<>(request.items().size());
        BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int totalUnits = 0;
        boolean hasLineBulk = false;

        for (QuoteLineItemRequest item : request.items()) {
            if (item == null || item.sku() == null || item.sku().isBlank() || item.quantity() <= 0) {
                throw new IllegalArgumentException("Each quote line item must have a valid SKU and quantity > 0");
            }
            ProductEntity product = productRepository.findById(item.sku().trim())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown SKU in quote: " + item.sku()));

            BigDecimal lineSubtotal = product.getPrice()
                    .multiply(BigDecimal.valueOf(item.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);

            lines.add(new PricedLineItemResponse(
                    product.getSku(),
                    product.getName(),
                    item.quantity(),
                    product.getPrice(),
                    lineSubtotal
            ));

            subtotal = subtotal.add(lineSubtotal);
            totalUnits += item.quantity();
            if (item.quantity() >= BULK_QUANTITY_THRESHOLD) {
                hasLineBulk = true;
            }
        }

        String promoCodeRaw = request.promoCode();
        boolean hasPromo = promoCodeRaw != null && !promoCodeRaw.isBlank();
        PromoCodeEntity validatedPromo = null;

        if (hasPromo) {
            String normalizedCode = promoCodeRaw.trim().toUpperCase(Locale.ROOT);
            PromoCodeEntity promo = promoCodeRepository.findById(normalizedCode).orElse(null);
            long nowMs = System.currentTimeMillis();
            if (promo == null || promo.isExpired(nowMs)) {
                throw new BranchHttpException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        "Promo code '" + normalizedCode + "' is unknown, inactive, or expired");
            }
            if (subtotal.compareTo(promo.getMinSpend()) < 0) {
                throw new BranchHttpException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        "Cart subtotal $" + subtotal + " does not meet minimum spend $"
                                + promo.getMinSpend() + " for promo '" + normalizedCode + "'");
            }
            validatedPromo = promo;
        }

        ExecutionBranch branch;
        BigDecimal discountAmount;
        String appliedPromoCode = null;

        if (validatedPromo != null) {
            // Valid coupon applied (and VIP loyalty bonus stacks if VIP/PLATINUM)
            BigDecimal promoRate = validatedPromo.getDiscountPercent()
                    .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
            discountAmount = subtotal.multiply(promoRate).setScale(2, RoundingMode.HALF_UP);
            appliedPromoCode = validatedPromo.getCode();
            branch = ExecutionBranch.QUOTE_PROMO_APPLIED;
        } else if (tier.isVipEligible()) {
            BigDecimal rate = (tier == CustomerTier.PLATINUM) ? PLATINUM_DISCOUNT_RATE : VIP_DISCOUNT_RATE;
            discountAmount = subtotal.multiply(rate).setScale(2, RoundingMode.HALF_UP);
            branch = ExecutionBranch.QUOTE_VIP_TIER;
        } else if (hasLineBulk || totalUnits >= BULK_QUANTITY_THRESHOLD) {
            discountAmount = subtotal.multiply(BULK_DISCOUNT_RATE).setScale(2, RoundingMode.HALF_UP);
            branch = ExecutionBranch.QUOTE_BULK_DISCOUNT;
        } else {
            discountAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            branch = ExecutionBranch.QUOTE_STANDARD;
        }

        BigDecimal discountedSubtotal = subtotal.subtract(discountAmount).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        BigDecimal taxAmount = discountedSubtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal shippingAmount = (tier.isVipEligible() || discountedSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0)
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : STANDARD_SHIPPING;
        BigDecimal totalAmount = discountedSubtotal.add(taxAmount).add(shippingAmount).setScale(2, RoundingMode.HALF_UP);

        PricingQuoteResponse response = new PricingQuoteResponse(
                lines,
                subtotal,
                discountAmount,
                taxAmount,
                shippingAmount,
                totalAmount,
                tier.name(),
                appliedPromoCode,
                branch
        );
        return new BranchOutcome<>(branch, response);
    }
}
