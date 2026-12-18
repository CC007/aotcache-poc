package com.example.aotcache.store.service;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.ReservationStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.example.aotcache.store.web.BranchResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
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
    public BranchResult<InventoryStatusResponse> getInventoryStatus(String rawSku) {
        String sku = normalizeOptional(rawSku);
        if (sku == null) {
            throw productNotFound("");
        }

        InventoryItemEntity item = inventoryRepository.findBySku(sku)
                .orElseThrow(() -> productNotFound(sku));

        boolean lowStock = item.isLowStock();
        InventoryStatusResponse response = new InventoryStatusResponse(
                item.getSku(),
                item.getAvailableQuantity(),
                item.getReservedQuantity(),
                item.getLowStockThreshold(),
                lowStock,
                item.getUpdatedAt());

        ExecutionBranch branch = lowStock
                ? ExecutionBranch.INVENTORY_LOW_STOCK_ALERT
                : ExecutionBranch.INVENTORY_IN_STOCK;
        return BranchResult.of(branch, response);
    }

    @Transactional
    public BranchResult<InventoryReserveResponse> reserveStock(InventoryReserveRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Inventory reservation request payload must not be null");
        }
        String sku = normalizeOptional(request.sku());
        if (sku == null) {
            throw new IllegalArgumentException("Inventory reservation SKU must not be blank");
        }
        if (request.requestedQuantity() <= 0) {
            throw new IllegalArgumentException("requestedQuantity must be positive");
        }

        InventoryItemEntity item = inventoryRepository.findBySku(sku)
                .orElseThrow(() -> productNotFound(sku));

        int availableBefore = item.getAvailableQuantity();
        int requestedQuantity = request.requestedQuantity();
        boolean allowPartial = request.allowPartial();

        if (availableBefore <= 0 || (!allowPartial && availableBefore < requestedQuantity)) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("sku", item.getSku());
            details.put("requestedQuantity", Integer.toString(requestedQuantity));
            details.put("availableQuantity", Integer.toString(availableBefore));
            details.put("allowPartial", Boolean.toString(allowPartial));
            throw new BranchBusinessException(
                    ExecutionBranch.RESERVE_OUT_OF_STOCK,
                    "OUT_OF_STOCK",
                    "Insufficient stock for SKU '" + item.getSku()
                            + "' (requested " + requestedQuantity + ", available " + availableBefore + ")",
                    details);
        }

        Instant now = Instant.now(clock);
        int reservedQty = item.reserveUpTo(requestedQuantity, allowPartial, now);
        InventoryItemEntity persisted = inventoryRepository.saveAndFlush(item);

        String reservationId = "resv-" + UUID.randomUUID();
        Instant expiresAt = now.plus(RESERVATION_TTL);

        if (reservedQty == requestedQuantity) {
            InventoryReserveResponse response = new InventoryReserveResponse(
                    reservationId,
                    persisted.getSku(),
                    requestedQuantity,
                    reservedQty,
                    persisted.getAvailableQuantity(),
                    ReservationStatus.RESERVED_FULL,
                    expiresAt);
            return BranchResult.of(ExecutionBranch.RESERVE_FULL, response);
        }

        InventoryReserveResponse partialResponse = new InventoryReserveResponse(
                reservationId,
                persisted.getSku(),
                requestedQuantity,
                reservedQty,
                persisted.getAvailableQuantity(),
                ReservationStatus.RESERVED_PARTIAL,
                expiresAt);
        return BranchResult.of(ExecutionBranch.RESERVE_PARTIAL_ALLOWED, partialResponse);
    }

    private static BranchBusinessException productNotFound(String sku) {
        return new BranchBusinessException(
                ExecutionBranch.PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Inventory record for SKU '" + sku + "' was not found",
                Map.of("sku", sku));
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
