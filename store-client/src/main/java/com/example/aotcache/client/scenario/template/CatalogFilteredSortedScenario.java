package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.ProductSort;

/**
 * Deterministic scenario template for {@link ExecutionBranch#CATALOG_FILTERED_SORTED}.
 */
public record CatalogFilteredSortedScenario() implements CatalogScenarioTemplate {

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.CATALOG_FILTERED_SORTED;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.PRODUCTS_PATH
                + "?category=ELECTRONICS&minPrice=25.00&maxPrice=500.00&sort="
                + ProductSort.PRICE_ASC.name()
                + "&page=0&size=20";
    }

    @Override
    public String description() {
        return "Filtered category and price-range catalog query with explicit sort";
    }
}
