package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.ProductStatus;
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
}
