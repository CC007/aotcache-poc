package com.example.aotcache.store.contract;

import java.math.BigDecimal;
import java.util.List;

public record ProductSummaryResponse(
        String sku,
        String name,
        ProductCategory category,
        BigDecimal price,
        boolean active,
        boolean featured,
        int popularityScore
) {
}
