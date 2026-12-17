package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#PRODUCT_NOT_FOUND}.
 */
public record ProductNotFoundScenario() implements CatalogScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.PRODUCT_NOT_FOUND;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.PRODUCTS_PATH + "/" + SEED_MISSING_SKU;
    }

    @Override
    public String description() {
        return "Unknown SKU lookup returning 404 Not Found";
    }
}
