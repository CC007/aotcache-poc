package com.example.aotcache.store.repository;

import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import java.math.BigDecimal;

/**
 * Read-only JPQL constructor projection record joining catalog product metadata with live
 * warehouse availability without hydrating managed JPA entity snapshots.
 */
public record ProductCatalogProjection(
        String sku,
        String name,
        String category,
        BigDecimal unitPrice,
        ProductStatus status,
        boolean featured,
        int popularityScore,
        int availableQuantity) {

    public ProductSummaryResponse toSummaryResponse() {
        return new ProductSummaryResponse(
                sku,
                name,
                category,
                unitPrice,
                status,
                featured,
                popularityScore,
                availableQuantity);
    }
}
