package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#PRODUCT_DETAIL_ACTIVE}.
 */
public record ProductDetailActiveScenario() implements CatalogScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.PRODUCT_DETAIL_ACTIVE;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.PRODUCTS_PATH + "/" + SEED_ACTIVE_SKU;
    }

    @Override
    public String description() {
        return "Active SKU product detail lookup with stock summary";
    }
}
