package com.example.aotcache.store.domain;

import static java.util.Objects.requireNonNull;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * Portable JPA entity representing an immutable line item belonging to an {@link OrderEntity}.
 */
@Entity
@Table(
        name = "order_items",
        indexes = {
            @Index(name = "idx_order_items_order_id", columnList = "order_id"),
            @Index(name = "idx_order_items_sku", columnList = "sku")
        })
public class OrderItemEntity {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private @Nullable OrderEntity order;

    @Column(name = "sku", length = 64, nullable = false, updatable = false)
    private String sku;

    @Column(name = "product_name", length = 200, nullable = false, updatable = false)
    private String productName;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "unit_price", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "line_total", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal lineTotal;

    @SuppressWarnings("NullAway.Init")
    protected OrderItemEntity() {
    }

    public OrderItemEntity(
            String id,
            String sku,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {
        this.id = requireNonNull(id, "id");
        this.sku = requireNonNull(sku, "sku");
        this.productName = requireNonNull(productName, "productName");
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        this.quantity = quantity;
        this.unitPrice = requireNonNull(unitPrice, "unitPrice");
        this.lineTotal = requireNonNull(lineTotal, "lineTotal");
    }

    void attachToOrder(OrderEntity order) {
        requireNonNull(order, "order");
        if (this.order != null && this.order != order) {
            throw new IllegalStateException("OrderItemEntity is already attached to an order");
        }
        this.order = order;
    }

    public String getId() {
        return id;
    }

    public @Nullable OrderEntity getOrder() {
        return order;
    }

    public String getSku() {
        return sku;
    }

    public String getProductName() {
        return productName;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }
}
