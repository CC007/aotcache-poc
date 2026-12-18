package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#PRODUCT_DETAIL_DISCONTINUED}.
 */
public record ProductDetailDiscontinuedScenario() implements CatalogScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;
    }

    @Override
    public String requestPath() {
        return ApiPaths.productBySku(SEED_DISCONTINUED_SKU);
    }

    @Override
    public String description() {
        return "Discontinued SKU lookup returning replacement SKU suggestions";
    }
}
