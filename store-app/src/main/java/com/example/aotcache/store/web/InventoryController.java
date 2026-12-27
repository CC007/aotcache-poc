package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.INVENTORY_BY_SKU_TEMPLATE;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;

import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.store.service.InventoryService;
import jakarta.persistence.OptimisticLockException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping(INVENTORY_BY_SKU_TEMPLATE)
    public ResponseEntity<InventoryStatusResponse> getStatus(@PathVariable("sku") String sku) {
        return BranchResponse.of(inventoryService.getStatus(sku));
    }

    @PostMapping(INVENTORY_RESERVE)
    public ResponseEntity<InventoryReserveResponse> reserve(@RequestBody InventoryReserveRequest request) {
        try {
            // Catch outside the transactional proxy, including failures during commit.
            return BranchResponse.of(inventoryService.reserve(request));
        } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
            throw new BranchBusinessException(RESERVE_OUT_OF_STOCK, "INVENTORY_CONFLICT",
                    "Inventory changed concurrently; retry the reservation");
        }
    }
}
