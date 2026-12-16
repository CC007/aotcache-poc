package com.example.aotcache.store.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(
        name = "inventory_items",
        indexes = {
            @Index(name = "idx_inventory_sku", columnList = "sku", unique = true)
        })
public class InventoryItemEntity {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "sku", length = 64, nullable = false, unique = true)
    private String sku;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold;

    @Column(name = "warehouse_code", length = 32, nullable = false)
    private String warehouseCode;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected InventoryItemEntity() {
    }

    public InventoryItemEntity(
            String id,
            String sku,
            int availableQuantity,
            int reservedQuantity,
            int lowStockThreshold,
            String warehouseCode,
            Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.sku = Objects.requireNonNull(sku, "sku");
        this.availableQuantity = availableQuantity;
        this.reservedQuantity = reservedQuantity;
        this.lowStockThreshold = lowStockThreshold;
        this.warehouseCode = Objects.requireNonNull(warehouseCode, "warehouseCode");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public void setAvailableQuantity(int availableQuantity) {
        this.availableQuantity = availableQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public void setReservedQuantity(int reservedQuantity) {
        this.reservedQuantity = reservedQuantity;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public void setLowStockThreshold(int lowStockThreshold) {
        this.lowStockThreshold = lowStockThreshold;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public void setWarehouseCode(String warehouseCode) {
        this.warehouseCode = warehouseCode;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public boolean isLowStock() {
        return availableQuantity <= lowStockThreshold;
    }

    public int reserveUpTo(int requestedQuantity, boolean allowPartial, Instant now) {
        if (requestedQuantity <= 0) {
            throw new IllegalArgumentException("requestedQuantity must be positive");
        }
        if (availableQuantity >= requestedQuantity) {
            availableQuantity -= requestedQuantity;
            reservedQuantity += requestedQuantity;
            updatedAt = Objects.requireNonNull(now, "now");
            return requestedQuantity;
        }
        if (allowPartial && availableQuantity > 0) {
            int allocated = availableQuantity;
            availableQuantity = 0;
            reservedQuantity += allocated;
            updatedAt = Objects.requireNonNull(now, "now");
            return allocated;
        }
        return 0;
    }
}
