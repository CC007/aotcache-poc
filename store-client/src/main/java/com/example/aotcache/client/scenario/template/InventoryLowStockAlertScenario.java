package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#INVENTORY_LOW_STOCK_ALERT}.
 */
public record InventoryLowStockAlertScenario() implements InventoryScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
    }

    @Override
    public String requestPath() {
        return ApiPaths.inventoryBySku(SEED_LOW_STOCK_SKU);
    }

    @Override
    public String description() {
        return "Inventory status lookup triggering low-stock scarcity alert";
    }
}
