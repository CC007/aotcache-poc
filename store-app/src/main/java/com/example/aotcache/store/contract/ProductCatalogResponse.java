package com.example.aotcache.store.contract;

import java.util.List;

public record ProductCatalogResponse(
        List<ProductSummaryResponse> items,
        int count,
        ExecutionBranch branch
) {
}
