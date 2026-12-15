package com.example.aotcache.store.contract;

import java.math.BigDecimal;
import java.util.List;

public record ProductDetailResponse(
        String sku,
        String name,
        String description,
        ProductCategory category,
        BigDecimal price,
        boolean active,
        boolean discontinued,
        int availableStock,
        int reservedStock,
        List<String> replacementSkus,
        ExecutionBranch branch
) {
}
