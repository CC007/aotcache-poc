package com.example.aotcache.store.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

import static java.util.Objects.requireNonNull;

/**
 * Immutable Java 27 {@code record} {@link Embeddable} capturing the monetary breakdown of an
 * {@link OrderEntity} across portable relational columns.
 */
@Embeddable
public record OrderTotals(
        @Column(name = "subtotal", precision = 12, scale = 2, nullable = false, updatable = false)
        BigDecimal subtotal,
        @Column(name = "discount_total", precision = 12, scale = 2, nullable = false, updatable = false)
        BigDecimal discountTotal,
        @Column(name = "tax_amount", precision = 12, scale = 2, nullable = false, updatable = false)
        BigDecimal taxAmount,
        @Column(name = "shipping_fee", precision = 12, scale = 2, nullable = false, updatable = false)
        BigDecimal shippingFee,
        @Column(name = "grand_total", precision = 12, scale = 2, nullable = false, updatable = false)
        BigDecimal grandTotal) {

    public OrderTotals {
        requireNonNull(subtotal, "subtotal");
        requireNonNull(discountTotal, "discountTotal");
        requireNonNull(taxAmount, "taxAmount");
        requireNonNull(shippingFee, "shippingFee");
        requireNonNull(grandTotal, "grandTotal");
    }
}
