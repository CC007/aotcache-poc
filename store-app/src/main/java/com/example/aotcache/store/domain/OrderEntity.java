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
import java.util.Objects;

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

    @Column(name = "customer_id", length = 64, nullable = false)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_tier", length = 32, nullable = false)
    private CustomerTier customerTier;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private OrderStatus status;

    @Column(name = "expedited", nullable = false)
    private boolean expedited;

    @Column(name = "idempotency_key", length = 128, unique = true)
    private String idempotencyKey;

    @Column(name = "promo_code", length = 64)
    private String promoCode;

    @Column(name = "subtotal", precision = 12, scale = 2, nullable = false)
    private BigDecimal subtotal;

    @Column(name = "discount_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal discountTotal;

    @Column(name = "tax_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal taxAmount;

    @Column(name = "shipping_fee", precision = 12, scale = 2, nullable = false)
    private BigDecimal shippingFee;

    @Column(name = "grand_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal grandTotal;

    @Column(name = "loyalty_points_earned", nullable = false)
    private int loyaltyPointsEarned;

    @Column(name = "cached_response_payload", length = 4096)
    private String cachedResponsePayload;

    @Column(name = "created_at", nullable = false)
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
        this.id = Objects.requireNonNull(id, "id");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.customerTier = Objects.requireNonNull(customerTier, "customerTier");
        this.status = Objects.requireNonNull(status, "status");
        this.expedited = expedited;
        this.idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey;
        this.promoCode = (promoCode == null || promoCode.isBlank()) ? null : promoCode;
        this.subtotal = Objects.requireNonNull(subtotal, "subtotal");
        this.discountTotal = Objects.requireNonNull(discountTotal, "discountTotal");
        this.taxAmount = Objects.requireNonNull(taxAmount, "taxAmount");
        this.shippingFee = Objects.requireNonNull(shippingFee, "shippingFee");
        this.grandTotal = Objects.requireNonNull(grandTotal, "grandTotal");
        this.loyaltyPointsEarned = loyaltyPointsEarned;
        this.cachedResponsePayload = cachedResponsePayload;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public void addItem(OrderItemEntity item) {
        Objects.requireNonNull(item, "item");
        item.setOrder(this);
        this.items.add(item);
    }

    public String getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public CustomerTier getCustomerTier() {
        return customerTier;
    }

    public void setCustomerTier(CustomerTier customerTier) {
        this.customerTier = customerTier;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public boolean isExpedited() {
        return expedited;
    }

    public void setExpedited(boolean expedited) {
        this.expedited = expedited;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getPromoCode() {
        return promoCode;
    }

    public void setPromoCode(String promoCode) {
        this.promoCode = promoCode;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public void setDiscountTotal(BigDecimal discountTotal) {
        this.discountTotal = discountTotal;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public void setTaxAmount(BigDecimal taxAmount) {
        this.taxAmount = taxAmount;
    }

    public BigDecimal getShippingFee() {
        return shippingFee;
    }

    public void setShippingFee(BigDecimal shippingFee) {
        this.shippingFee = shippingFee;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public void setGrandTotal(BigDecimal grandTotal) {
        this.grandTotal = grandTotal;
    }

    public int getLoyaltyPointsEarned() {
        return loyaltyPointsEarned;
    }

    public void setLoyaltyPointsEarned(int loyaltyPointsEarned) {
        this.loyaltyPointsEarned = loyaltyPointsEarned;
    }

    public String getCachedResponsePayload() {
        return cachedResponsePayload;
    }

    public void setCachedResponsePayload(String cachedResponsePayload) {
        this.cachedResponsePayload = cachedResponsePayload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public List<OrderItemEntity> getItems() {
        return Collections.unmodifiableList(items);
    }
}
