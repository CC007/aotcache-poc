package com.example.aotcache.store.service;

import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_FULL;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_PARTIAL;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.example.aotcache.store.web.BranchResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements all 5 Inventory execution branches across status queries
 * ({@code INVENTORY_IN_STOCK}, {@code INVENTORY_LOW_STOCK_ALERT}) and optimistic-locked
 * flash-sale stock reservations ({@code RESERVE_FULL}, {@code RESERVE_PARTIAL_ALLOWED},
 * {@code RESERVE_OUT_OF_STOCK}).
 */
@Service
public class InventoryService {

    public static final Duration RESERVATION_TTL = Duration.ofMinutes(15);

    private final InventoryRepository inventoryRepository;
    private final Clock clock;

    @Autowired
    public InventoryService(InventoryRepository inventoryRepository) {
        this(inventoryRepository, Clock.systemUTC());
    }

    public InventoryService(InventoryRepository inventoryRepository, Clock clock) {
        this.inventoryRepository = requireNonNull(inventoryRepository, "inventoryRepository");
        this.clock = requireNonNull(clock, "clock");
    }

    @Transactional(readOnly = true)
    public BranchResult<InventoryStatusResponse> getInventoryStatus(@Nullable String rawSku) {
        var sku = normalizeOptional(rawSku);
        if (sku == null) {
            throw productNotFound("");
        }

        var item = inventoryRepository.findBySku(sku)
                .orElseThrow(() -> productNotFound(sku));

        var lowStock = item.isLowStock();
        var response = new InventoryStatusResponse(
                item.getSku(),
                item.getAvailableQuantity(),
                item.getReservedQuantity(),
                item.getLowStockThreshold(),
                lowStock,
                item.getUpdatedAt());

        var branch = lowStock
                ? INVENTORY_LOW_STOCK_ALERT
                : INVENTORY_IN_STOCK;
        return BranchResult.of(branch, response);
    }

    @Transactional
    public BranchResult<InventoryReserveResponse> reserveStock(@Nullable InventoryReserveRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Inventory reservation request payload must not be null");
        }
        var sku = normalizeOptional(request.sku());
        if (sku == null) {
            throw new IllegalArgumentException("Inventory reservation SKU must not be blank");
        }
        if (request.requestedQuantity() <= 0) {
            throw new IllegalArgumentException("requestedQuantity must be positive");
        }

        var item = inventoryRepository.findBySku(sku)
                .orElseThrow(() -> productNotFound(sku));

        var availableBefore = item.getAvailableQuantity();
        var requestedQuantity = request.requestedQuantity();
        var allowPartial = request.allowPartial();

        if (availableBefore <= 0 || (!allowPartial && availableBefore < requestedQuantity)) {
            var details = new LinkedHashMap<String, String>();
            details.put("sku", item.getSku());
            details.put("requestedQuantity", Integer.toString(requestedQuantity));
            details.put("availableQuantity", Integer.toString(availableBefore));
            details.put("allowPartial", Boolean.toString(allowPartial));
            throw new BranchBusinessException(
                    RESERVE_OUT_OF_STOCK,
                    "OUT_OF_STOCK",
                    "Insufficient stock for SKU '" + item.getSku()
                            + "' (requested " + requestedQuantity + ", available " + availableBefore + ")",
                    details);
        }

        var now = Instant.now(clock);
        var reservedQty = item.reserveUpTo(requestedQuantity, allowPartial, now);
        var persisted = inventoryRepository.saveAndFlush(item);

        var reservationId = "resv-" + UUID.randomUUID();
        var expiresAt = now.plus(RESERVATION_TTL);

        if (reservedQty == requestedQuantity) {
            var response = new InventoryReserveResponse(
                    reservationId,
                    persisted.getSku(),
                    requestedQuantity,
                    reservedQty,
                    persisted.getAvailableQuantity(),
                    RESERVED_FULL,
                    expiresAt);
            return BranchResult.of(RESERVE_FULL, response);
        }

        var partialResponse = new InventoryReserveResponse(
                reservationId,
                persisted.getSku(),
                requestedQuantity,
                reservedQty,
                persisted.getAvailableQuantity(),
                RESERVED_PARTIAL,
                expiresAt);
        return BranchResult.of(RESERVE_PARTIAL_ALLOWED, partialResponse);
    }

    private static BranchBusinessException productNotFound(String sku) {
        return new BranchBusinessException(
                PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Inventory record for SKU '" + sku + "' was not found",
                Map.of("sku", sku));
    }

    private static @Nullable String normalizeOptional(@Nullable String value) {
        if (value == null) {
            return null;
        }
        var trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
