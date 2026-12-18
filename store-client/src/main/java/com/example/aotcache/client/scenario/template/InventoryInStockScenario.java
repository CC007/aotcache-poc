package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#INVENTORY_IN_STOCK}.
 */
public record InventoryInStockScenario() implements InventoryScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.INVENTORY_IN_STOCK;
    }

    @Override
    public String requestPath() {
        return ApiPaths.inventoryBySku(SEED_ACTIVE_SKU);
    }

    @Override
    public String description() {
        return "Inventory status lookup for SKU comfortably above low-stock threshold";
    }
}
