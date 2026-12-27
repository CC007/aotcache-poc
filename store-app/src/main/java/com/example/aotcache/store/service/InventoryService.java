package com.example.aotcache.store.service;

import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_FULL;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_PARTIAL;

import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.example.aotcache.store.web.BranchResult;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;

    public InventoryService(InventoryRepository inventoryRepository) {
        this.inventoryRepository = inventoryRepository;
    }

    @Transactional(readOnly = true)
    public BranchResult<InventoryStatusResponse> getStatus(String sku) {
        var item = findItem(sku);
        var lowStock = item.isLowStock();
        var response = new InventoryStatusResponse(
                item.getSku(), item.getAvailableQuantity(), item.getReservedQuantity(),
                item.getLowStockThreshold(), lowStock, item.getUpdatedAt());
        return BranchResult.of(lowStock ? INVENTORY_LOW_STOCK_ALERT : INVENTORY_IN_STOCK, response);
    }

    @Transactional
    public BranchResult<InventoryReserveResponse> reserve(InventoryReserveRequest request) {
        if (request.sku() == null || request.sku().isBlank()) {
            throw new IllegalArgumentException("sku must not be blank");
        }
        if (request.customerId() == null || request.customerId().isBlank()) {
            throw new IllegalArgumentException("customerId must not be blank");
        }
        if (request.requestedQuantity() <= 0) {
            throw new IllegalArgumentException("requestedQuantity must be positive");
        }
        var item = findItem(request.sku());
        var possibleAllocation = item.getAvailableQuantity() >= request.requestedQuantity()
                ? request.requestedQuantity()
                : request.allowPartial() ? item.getAvailableQuantity() : 0;
        if (possibleAllocation > Integer.MAX_VALUE - item.getReservedQuantity()) {
            throw new BranchBusinessException(RESERVE_OUT_OF_STOCK, "INVENTORY_CAPACITY_EXCEEDED",
                    "Inventory reservation capacity exceeded", Map.of("sku", item.getSku()));
        }
        var allocated = item.reserveUpTo(request.requestedQuantity(), request.allowPartial(), Instant.now());
        if (allocated == 0) {
            throw new BranchBusinessException(RESERVE_OUT_OF_STOCK, "OUT_OF_STOCK",
                    "Requested inventory is unavailable", Map.of("sku", item.getSku()));
        }

        // Flush while inside the transaction so optimistic conflicts are translated by Spring Data.
        inventoryRepository.saveAndFlush(item);
        var full = allocated == request.requestedQuantity();
        // Inventory tracks aggregate reservations only; it does not implement expiry or release.
        var response = new InventoryReserveResponse(
                UUID.randomUUID().toString(), item.getSku(), request.requestedQuantity(), allocated,
                item.getAvailableQuantity(), full ? RESERVED_FULL : RESERVED_PARTIAL, null);
        return BranchResult.of(full ? RESERVE_FULL : RESERVE_PARTIAL_ALLOWED, response);
    }

    private InventoryItemEntity findItem(String sku) {
        return inventoryRepository.findBySku(sku.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory SKU not found"));
    }
}
