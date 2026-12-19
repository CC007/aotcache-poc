package com.example.aotcache.store.service;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.repository.ProductCatalogProjection;
import java.util.List;

/**
 * Stateless wire-to-persistence translator between {@code :api-contract} Catalog DTOs/enums
 * and {@code :store-persistence} JPA entities, projections, and domain enums.
 */
public enum CatalogMapper {
    ; // no instance

    public static com.example.aotcache.contract.ProductStatus toWireStatus(ProductStatus status) {
        requireNonNull(status, "status");
        return switch (status) {
            case ACTIVE -> com.example.aotcache.contract.ProductStatus.ACTIVE;
            case DISCONTINUED -> com.example.aotcache.contract.ProductStatus.DISCONTINUED;
        };
    }

    public static ProductStatus toDomainStatus(com.example.aotcache.contract.ProductStatus status) {
        requireNonNull(status, "status");
        return switch (status) {
            case ACTIVE -> ProductStatus.ACTIVE;
            case DISCONTINUED -> ProductStatus.DISCONTINUED;
        };
    }

    public static ProductSummaryResponse toSummaryResponse(ProductCatalogProjection projection) {
        requireNonNull(projection, "projection");
        return new ProductSummaryResponse(
                projection.sku(),
                projection.name(),
                projection.category(),
                projection.unitPrice(),
                toWireStatus(projection.status()),
                projection.featured(),
                projection.popularityScore(),
                projection.availableQuantity());
    }

    public static ProductSummaryResponse toSummaryResponse(
            ProductEntity product,
            InventoryItemEntity inventory) {
        requireNonNull(product, "product");
        var availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        return new ProductSummaryResponse(
                product.getSku(),
                product.getName(),
                product.getCategory(),
                product.getUnitPrice(),
                toWireStatus(product.getStatus()),
                product.isFeatured(),
                product.getPopularityScore(),
                availableStock);
    }

    public static ProductDetailResponse toDetailResponse(
            ProductEntity product,
            InventoryItemEntity inventory,
            List<String> replacementSkus) {
        requireNonNull(product, "product");
        var availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        var lowStock = inventory == null || inventory.isLowStock();
        return new ProductDetailResponse(
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getUnitPrice(),
                toWireStatus(product.getStatus()),
                product.isFeatured(),
                product.getPopularityScore(),
                availableStock,
                lowStock,
                replacementSkus);
    }
}
