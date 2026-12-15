package com.example.aotcache.store.persistence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "orders",
        indexes = {
            @Index(name = "idx_orders_idempotency_key", columnList = "idempotency_key", unique = true),
            @Index(name = "idx_orders_customer_id", columnList = "customer_id")
        }
)
public class OrderEntity {

    @Id
    @Column(name = "order_id", length = 64, nullable = false)
    private String orderId;

    @Column(name = "idempotency_key", length = 128, unique = true)
    private String idempotencyKey;

    @Column(name = "customer_id", length = 80, nullable = false)
    private String customerId;

    @Column(name = "customer_tier", length = 32, nullable = false)
    private String customerTier;

    @Column(name = "status", length = 40, nullable = false)
    private String status;

    @Column(name = "expedited", nullable = false)
    private boolean expedited;

    @Column(name = "loyalty_points_earned", nullable = false)
    private int loyaltyPointsEarned;

    @Column(name = "subtotal", precision = 12, scale = 2, nullable = false)
    private BigDecimal subtotal;

    @Column(name = "discount_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal discountAmount;

    @Column(name = "tax_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal taxAmount;

    @Column(name = "shipping_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal shippingAmount;

    @Column(name = "total_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal totalAmount;

    @Column(name = "created_at_epoch_ms", nullable = false)
    private long createdAtEpochMs;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("lineNumber ASC")
    private List<OrderLineEntity> lines = new ArrayList<>();

    protected OrderEntity() {
    }

    public OrderEntity(
            String orderId,
            String idempotencyKey,
            String customerId,
            String customerTier,
            String status,
            boolean expedited,
            int loyaltyPointsEarned,
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal shippingAmount,
            BigDecimal totalAmount,
            long createdAtEpochMs
    ) {
        this.orderId = orderId;
        this.idempotencyKey = idempotencyKey;
        this.customerId = customerId;
        this.customerTier = customerTier;
        this.status = status;
        this.expedited = expedited;
        this.loyaltyPointsEarned = loyaltyPointsEarned;
        this.subtotal = subtotal;
        this.discountAmount = discountAmount;
        this.taxAmount = taxAmount;
        this.shippingAmount = shippingAmount;
        this.totalAmount = totalAmount;
        this.createdAtEpochMs = createdAtEpochMs;
    }

    public void addLine(OrderLineEntity line) {
        line.setOrder(this);
        this.lines.add(line);
    }

    public String getOrderId() {
        return orderId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getCustomerTier() {
        return customerTier;
    }

    public String getStatus() {
        return status;
    }

    public boolean isExpedited() {
        return expedited;
    }

    public int getLoyaltyPointsEarned() {
        return loyaltyPointsEarned;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getShippingAmount() {
        return shippingAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public long getCreatedAtEpochMs() {
        return createdAtEpochMs;
    }

    public List<OrderLineEntity> getLines() {
        return lines;
    }
}
