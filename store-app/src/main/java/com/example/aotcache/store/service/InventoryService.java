package com.example.aotcache.store.service;

import com.example.aotcache.store.config.DatabaseWriteCoordinator;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.InventoryReserveRequest;
import com.example.aotcache.store.contract.InventoryReserveResponse;
import com.example.aotcache.store.contract.InventoryStatusResponse;
import com.example.aotcache.store.persistence.InventoryEntity;
import com.example.aotcache.store.persistence.InventoryRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final DatabaseWriteCoordinator writeCoordinator;
    private final TransactionTemplate transactionTemplate;

    public InventoryService(
            InventoryRepository inventoryRepository,
            DatabaseWriteCoordinator writeCoordinator,
            TransactionTemplate transactionTemplate
    ) {
        this.inventoryRepository = inventoryRepository;
        this.writeCoordinator = writeCoordinator;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public BranchOutcome<InventoryStatusResponse> getStockStatus(String sku) {
        if (sku == null || sku.isBlank()) {
            throw new BranchHttpException(
                    HttpStatus.NOT_FOUND,
                    ExecutionBranch.PRODUCT_NOT_FOUND,
                    "SKU must not be blank");
        }
        String normalizedSku = sku.trim();
        InventoryEntity inventory = inventoryRepository.findById(normalizedSku)
                .orElseThrow(() -> new BranchHttpException(
                        HttpStatus.NOT_FOUND,
                        ExecutionBranch.PRODUCT_NOT_FOUND,
                        "Inventory not found for SKU: " + normalizedSku));

        boolean lowStock = inventory.getAvailableStock() <= inventory.getLowStockThreshold();
        ExecutionBranch branch = lowStock
                ? ExecutionBranch.INVENTORY_LOW_STOCK_ALERT
                : ExecutionBranch.INVENTORY_IN_STOCK;

        InventoryStatusResponse response = new InventoryStatusResponse(
                inventory.getSku(),
                inventory.getAvailableStock(),
                inventory.getReservedStock(),
                inventory.getLowStockThreshold(),
                lowStock,
                branch
        );
        return new BranchOutcome<>(branch, response);
    }

    public BranchOutcome<InventoryReserveResponse> reserveStock(InventoryReserveRequest request) {
        if (request == null || request.sku() == null || request.sku().isBlank() || request.quantity() <= 0) {
            throw new IllegalArgumentException("Inventory reservation requires a non-blank SKU and quantity > 0");
        }
        String normalizedSku = request.sku().trim();

        return writeCoordinator.executeWrite(() -> transactionTemplate.execute(status -> {
            InventoryEntity inventory = inventoryRepository.findById(normalizedSku)
                    .orElseThrow(() -> new BranchHttpException(
                            HttpStatus.NOT_FOUND,
                            ExecutionBranch.PRODUCT_NOT_FOUND,
                            "Inventory not found for SKU: " + normalizedSku));

            int available = inventory.getAvailableStock();
            int requested = request.quantity();

            if (available <= 0 || (available < requested && !request.allowPartial())) {
                throw new BranchHttpException(
                        HttpStatus.CONFLICT,
                        ExecutionBranch.RESERVE_OUT_OF_STOCK,
                        "Insufficient stock for SKU " + normalizedSku
                                + " (requested=" + requested + ", available=" + available + ")");
            }

            boolean partial = available < requested;
            int reservedQty = partial ? available : requested;
            int remaining = available - reservedQty;

            inventory.setAvailableStock(remaining);
            inventory.setReservedStock(inventory.getReservedStock() + reservedQty);
            inventory.setUpdatedAtEpochMs(System.currentTimeMillis());
            inventoryRepository.saveAndFlush(inventory);

            ExecutionBranch branch = partial
                    ? ExecutionBranch.RESERVE_PARTIAL_ALLOWED
                    : ExecutionBranch.RESERVE_FULL;

            InventoryReserveResponse response = new InventoryReserveResponse(
                    "RES-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                    normalizedSku,
                    requested,
                    reservedQty,
                    remaining,
                    partial,
                    branch
            );
            return new BranchOutcome<>(branch, response);
        }));
    }
}
