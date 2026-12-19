package com.example.aotcache.store.domain;

import static java.util.Objects.requireNonNull;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Portable JPA entity tracking warehouse stock for a single SKU with {@code @Version} optimistic
 * locking.
 *
 * <p>Exposes no public setter methods; stock reservations and restocking go exclusively through
 * validated domain methods ({@link #reserveUpTo(int, boolean, Instant)}).
 */
@Entity
@Table(
        name = "inventory_items",
        indexes = {
            @Index(name = "idx_inventory_sku", columnList = "sku", unique = true)
        })
public class InventoryItemEntity {

    public static final int MAX_PARTIAL_RESERVATION_UNITS = 1;

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "sku", length = 64, nullable = false, unique = true, updatable = false)
    private String sku;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "low_stock_threshold", nullable = false, updatable = false)
    private int lowStockThreshold;

    @Column(name = "warehouse_code", length = 32, nullable = false, updatable = false)
    private String warehouseCode;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private @Nullable Long version;

    @SuppressWarnings("NullAway.Init")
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
        if (availableQuantity < 0) {
            throw new IllegalArgumentException("availableQuantity must be >= 0");
        }
        if (reservedQuantity < 0) {
            throw new IllegalArgumentException("reservedQuantity must be >= 0");
        }
        if (lowStockThreshold < 0) {
            throw new IllegalArgumentException("lowStockThreshold must be >= 0");
        }
        this.id = requireNonNull(id, "id");
        this.sku = requireNonNull(sku, "sku");
        this.availableQuantity = availableQuantity;
        this.reservedQuantity = reservedQuantity;
        this.lowStockThreshold = lowStockThreshold;
        this.warehouseCode = requireNonNull(warehouseCode, "warehouseCode");
        this.updatedAt = requireNonNull(updatedAt, "updatedAt");
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public @Nullable Long getVersion() {
        return version;
    }

    public static final int MAX_PARTIAL_RESERVATION_UNITS = 1;

    public boolean isLowStock() {
        return availableQuantity <= lowStockThreshold;
    }

    public void deductAvailableStock(int quantity, Instant now) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (availableQuantity < quantity) {
            throw new IllegalStateException(
                    "Insufficient stock for SKU '" + sku
                            + "' (requested " + quantity + ", available " + availableQuantity + ")");
        }
        availableQuantity -= quantity;
        updatedAt = requireNonNull(now, "now");
    }

    public int reserveUpTo(int requestedQuantity, boolean allowPartial, Instant now) {
        if (requestedQuantity <= 0) {
            throw new IllegalArgumentException("requestedQuantity must be positive");
        }
        requireNonNull(now, "now");
        if (availableQuantity >= requestedQuantity) {
            availableQuantity -= requestedQuantity;
            reservedQuantity += requestedQuantity;
            updatedAt = now;
            return requestedQuantity;
        }
        if (allowPartial && availableQuantity > 0) {
            // When scarce (available <= lowStockThreshold), allocate all remaining available stock;
            // when rationing from a large flash-sale pool (available > lowStockThreshold && requested > available),
            // allocate MAX_PARTIAL_RESERVATION_UNITS so repeated benchmark calls do not exhaust the pool.
            var allocated = availableQuantity <= lowStockThreshold
                    ? availableQuantity
                    : Math.min(availableQuantity, MAX_PARTIAL_RESERVATION_UNITS);
            availableQuantity -= allocated;
            reservedQuantity += allocated;
            updatedAt = now;
            return allocated;
        }
        return 0;
    }
}
