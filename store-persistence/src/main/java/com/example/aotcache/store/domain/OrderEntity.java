package com.example.aotcache.store.domain;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static java.util.Objects.requireNonNull;

/**
 * Portable JPA entity representing a persisted customer order and its line items.
 *
 * <p>Exposes no public setter methods; order header attributes are fixed at creation (`updatable = false`),
 * and line items are attached via {@link #addItem(OrderItemEntity)} when building the aggregate.
 */
@Entity
@Table(
        name = "orders",
        indexes = {
            @Index(name = "idx_orders_customer_id", columnList = "customer_id"),
            @Index(name = "idx_orders_idempotency_key", columnList = "idempotency_key", unique = true)
        })
public class OrderEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false, updatable = false)
    private String id;

    @Column(name = "customer_id", length = 64, nullable = false, updatable = false)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_tier", length = 32, nullable = false, updatable = false)
    private CustomerTier customerTier;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false, updatable = false)
    private OrderStatus status;

    @Column(name = "expedited", nullable = false, updatable = false)
    private boolean expedited;

    @Column(name = "idempotency_key", length = 128, unique = true, updatable = false)
    private String idempotencyKey;

    @Column(name = "promo_code", length = 64, updatable = false)
    private String promoCode;

    @Column(name = "subtotal", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal subtotal;

    @Column(name = "discount_total", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal discountTotal;

    @Column(name = "tax_amount", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal taxAmount;

    @Column(name = "shipping_fee", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal shippingFee;

    @Column(name = "grand_total", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal grandTotal;

    @Column(name = "loyalty_points_earned", nullable = false, updatable = false)
    private int loyaltyPointsEarned;

    @Column(name = "cached_response_payload", length = 4096, updatable = false)
    private String cachedResponsePayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sku ASC")
    private List<OrderItemEntity> items = new ArrayList<>();

    protected OrderEntity() {
    }

    public OrderEntity(
            String id,
            String customerId,
            CustomerTier customerTier,
            OrderStatus status,
            boolean expedited,
            String idempotencyKey,
            String promoCode,
            BigDecimal subtotal,
            BigDecimal discountTotal,
            BigDecimal taxAmount,
            BigDecimal shippingFee,
            BigDecimal grandTotal,
            int loyaltyPointsEarned,
            String cachedResponsePayload,
            Instant createdAt) {
        this.id = requireNonNull(id, "id");
        this.customerId = requireNonNull(customerId, "customerId");
        this.customerTier = requireNonNull(customerTier, "customerTier");
        this.status = requireNonNull(status, "status");
        this.expedited = expedited;
        this.idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey;
        this.promoCode = (promoCode == null || promoCode.isBlank()) ? null : promoCode;
        this.subtotal = requireNonNull(subtotal, "subtotal");
        this.discountTotal = requireNonNull(discountTotal, "discountTotal");
        this.taxAmount = requireNonNull(taxAmount, "taxAmount");
        this.shippingFee = requireNonNull(shippingFee, "shippingFee");
        this.grandTotal = requireNonNull(grandTotal, "grandTotal");
        this.loyaltyPointsEarned = loyaltyPointsEarned;
        this.cachedResponsePayload = cachedResponsePayload;
        this.createdAt = requireNonNull(createdAt, "createdAt");
    }

    public void addItem(OrderItemEntity item) {
        requireNonNull(item, "item");
        item.attachToOrder(this);
        this.items.add(item);
    }

    public String getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public CustomerTier getCustomerTier() {
        return customerTier;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public boolean isExpedited() {
        return expedited;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getPromoCode() {
        return promoCode;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getShippingFee() {
        return shippingFee;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public int getLoyaltyPointsEarned() {
        return loyaltyPointsEarned;
    }

    public String getCachedResponsePayload() {
        return cachedResponsePayload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<OrderItemEntity> getItems() {
        return Collections.unmodifiableList(items);
    }
}
