package com.example.aotcache.store.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "inventory")
public class InventoryEntity {

    @Id
    @Column(name = "sku", length = 64, nullable = false)
    private String sku;

    @Column(name = "available_stock", nullable = false)
    private int availableStock;

    @Column(name = "reserved_stock", nullable = false)
    private int reservedStock;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold;

    @Column(name = "updated_at_epoch_ms", nullable = false)
    private long updatedAtEpochMs;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected InventoryEntity() {
    }

    public InventoryEntity(
            String sku,
            int availableStock,
            int reservedStock,
            int lowStockThreshold,
            long updatedAtEpochMs
    ) {
        this.sku = sku;
        this.availableStock = availableStock;
        this.reservedStock = reservedStock;
        this.lowStockThreshold = lowStockThreshold;
        this.updatedAtEpochMs = updatedAtEpochMs;
    }

    public String getSku() {
        return sku;
    }

    public int getAvailableStock() {
        return availableStock;
    }

    public void setAvailableStock(int availableStock) {
        this.availableStock = availableStock;
    }

    public int getReservedStock() {
        return reservedStock;
    }

    public void setReservedStock(int reservedStock) {
        this.reservedStock = reservedStock;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public long getUpdatedAtEpochMs() {
        return updatedAtEpochMs;
    }

    public void setUpdatedAtEpochMs(long updatedAtEpochMs) {
        this.updatedAtEpochMs = updatedAtEpochMs;
    }

    public Long getVersion() {
        return version;
    }
}
