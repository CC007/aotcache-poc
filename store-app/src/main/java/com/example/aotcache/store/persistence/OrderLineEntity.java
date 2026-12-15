package com.example.aotcache.store.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(
        name = "order_lines",
        indexes = {
            @Index(name = "idx_order_lines_order_id", columnList = "order_id")
        }
)
public class OrderLineEntity {

    @Id
    @Column(name = "line_id", length = 80, nullable = false)
    private String lineId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private OrderEntity order;

    @Column(name = "line_number", nullable = false)
    private int lineNumber;

    @Column(name = "sku", length = 64, nullable = false)
    private String sku;

    @Column(name = "product_name", length = 180, nullable = false)
    private String productName;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "unit_price", precision = 12, scale = 2, nullable = false)
    private BigDecimal unitPrice;

    @Column(name = "line_total", precision = 12, scale = 2, nullable = false)
    private BigDecimal lineTotal;

    protected OrderLineEntity() {
    }

    public OrderLineEntity(
            String lineId,
            int lineNumber,
            String sku,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal
    ) {
        this.lineId = lineId;
        this.lineNumber = lineNumber;
        this.sku = sku;
        this.productName = productName;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.lineTotal = lineTotal;
    }

    void setOrder(OrderEntity order) {
        this.order = order;
    }

    public String getLineId() {
        return lineId;
    }

    public OrderEntity getOrder() {
        return order;
    }

    public int getLineNumber() {
        return lineNumber;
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
