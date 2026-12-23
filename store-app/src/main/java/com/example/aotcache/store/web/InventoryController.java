package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.INVENTORY_BY_SKU_TEMPLATE;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.store.service.InventoryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the Inventory domain ({@code GET /api/inventory/{sku}} and
 * {@code POST /api/inventory/reserve}), validating payloads via Jakarta Bean Validation and
 * emitting {@link ApiHeaders#EXECUTION_BRANCH} across all 5 Inventory execution branches.
 */
@Validated
@RestController
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = requireNonNull(inventoryService, "inventoryService");
    }

    @GetMapping(INVENTORY_BY_SKU_TEMPLATE)
    public ResponseEntity<InventoryStatusResponse> getInventoryStatus(@PathVariable("sku") @NotBlank String sku) {
        return BranchResponse.of(inventoryService.getInventoryStatus(sku));
    }

    @PostMapping(INVENTORY_RESERVE)
    public ResponseEntity<InventoryReserveResponse> reserveInventory(
            @Valid @NotNull @RequestBody ValidatedInventoryReserveBody body) {
        return BranchResponse.of(inventoryService.reserveStock(body.toContractRequest()));
    }

    public record ValidatedInventoryReserveBody(
            @NotBlank(message = "Inventory reservation SKU must not be blank") @Nullable String sku,
            @Positive(message = "requestedQuantity must be positive") int requestedQuantity,
            boolean allowPartial,
            @Nullable String customerId) {

        public InventoryReserveRequest toContractRequest() {
            return new InventoryReserveRequest(sku, requestedQuantity, allowPartial, customerId);
        }
    }
}
