package com.example.aotcache.store.domain;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Portable JPA entity representing a persisted customer order and its line items with
 * {@code @Version} optimistic locking.
 *
 * <p>Exposes no public setter methods; order state transitions and line item attachment go
 * exclusively through explicit domain methods ({@link #addItem(OrderItemEntity)},
 * {@link #recordCachedResponsePayload(String)}, {@link #transitionStatus(OrderStatus)}).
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
    @Column(name = "status", length = 32, nullable = false)
    private OrderStatus status;

    @Column(name = "expedited", nullable = false, updatable = false)
    private boolean expedited;

    @Column(name = "idempotency_key", length = 128, unique = true, updatable = false)
    private @Nullable String idempotencyKey;

    @Column(name = "promo_code", length = 64, updatable = false)
    private @Nullable String promoCode;

    @Embedded
    private OrderTotals totals;

    @Column(name = "loyalty_points_earned", nullable = false, updatable = false)
    private int loyaltyPointsEarned;

    @Column(name = "cached_response_payload", length = 4096)
    private @Nullable String cachedResponsePayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private @Nullable Long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sku ASC")
    private List<OrderItemEntity> items = new ArrayList<>();

    @SuppressWarnings("NullAway.Init")
    protected OrderEntity() {
    }

    public OrderEntity(
            String id,
            String customerId,
            CustomerTier customerTier,
            OrderStatus status,
            boolean expedited,
            @Nullable String idempotencyKey,
            @Nullable String promoCode,
            OrderTotals totals,
            int loyaltyPointsEarned,
            @Nullable String cachedResponsePayload,
            Instant createdAt) {
        this.id = requireNonNull(id, "id");
        this.customerId = requireNonNull(customerId, "customerId");
        this.customerTier = requireNonNull(customerTier, "customerTier");
        this.status = requireNonNull(status, "status");
        this.expedited = expedited;
        this.idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey;
        this.promoCode = (promoCode == null || promoCode.isBlank()) ? null : promoCode;
        this.totals = requireNonNull(totals, "totals");
        this.loyaltyPointsEarned = loyaltyPointsEarned;
        this.cachedResponsePayload = cachedResponsePayload;
        this.createdAt = requireNonNull(createdAt, "createdAt");
    }

    public void addItem(OrderItemEntity item) {
        requireNonNull(item, "item");
        item.attachToOrder(this);
        this.items.add(item);
    }

    public void recordCachedResponsePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("payload must not be null or blank");
        }
        this.cachedResponsePayload = payload;
    }

    public void transitionStatus(OrderStatus nextStatus) {
        this.status = requireNonNull(nextStatus, "nextStatus");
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

    public @Nullable String getIdempotencyKey() {
        return idempotencyKey;
    }

    public @Nullable String getPromoCode() {
        return promoCode;
    }

    public OrderTotals getTotals() {
        return totals;
    }

    public BigDecimal getSubtotal() {
        return totals.subtotal();
    }

    public BigDecimal getDiscountTotal() {
        return totals.discountTotal();
    }

    public BigDecimal getTaxAmount() {
        return totals.taxAmount();
    }

    public BigDecimal getShippingFee() {
        return totals.shippingFee();
    }

    public BigDecimal getGrandTotal() {
        return totals.grandTotal();
    }

    public int getLoyaltyPointsEarned() {
        return loyaltyPointsEarned;
    }

    public @Nullable String getCachedResponsePayload() {
        return cachedResponsePayload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public @Nullable Long getVersion() {
        return version;
    }

    public List<OrderItemEntity> getItems() {
        return Collections.unmodifiableList(items);
    }
}
