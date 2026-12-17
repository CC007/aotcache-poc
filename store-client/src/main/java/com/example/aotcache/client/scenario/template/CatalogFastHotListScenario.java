package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;

/**
 * Deterministic scenario template for {@link ExecutionBranch#CATALOG_FAST_HOT_LIST}.
 */
public record CatalogFastHotListScenario() implements CatalogScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.CATALOG_FAST_HOT_LIST;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.PRODUCTS_PATH + "?featuredOnly=true&page=0&size=20";
    }

    @Override
    public String description() {
        return "Unfiltered featured/hot products fast catalog query";
    }
}
