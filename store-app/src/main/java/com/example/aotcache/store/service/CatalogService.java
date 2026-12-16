package com.example.aotcache.store.service;

import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.example.aotcache.store.web.BranchResult;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements the 5 architectural Catalog execution branches across hot-list browsing,
 * filtered/sorted queries, active product lookups, discontinued replacement lookups,
 * and 404 SKU misses.
 */
@Service
@Transactional(readOnly = true)
public class CatalogService {

    private static final Comparator<ProductSummaryResponse> POPULARITY_DESC_COMPARATOR =
            Comparator.comparingInt(ProductSummaryResponse::popularityScore).reversed()
                    .thenComparing(ProductSummaryResponse::sku);

    private static final Comparator<ProductSummaryResponse> PRICE_ASC_COMPARATOR =
            Comparator.comparing(ProductSummaryResponse::unitPrice)
                    .thenComparing(ProductSummaryResponse::sku);

    private static final Comparator<ProductSummaryResponse> PRICE_DESC_COMPARATOR =
            Comparator.comparing(ProductSummaryResponse::unitPrice).reversed()
                    .thenComparing(ProductSummaryResponse::sku);

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;

    public CatalogService(ProductRepository productRepository, InventoryRepository inventoryRepository) {
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
    }

    public BranchResult<CatalogPageResponse> browseProducts(
            String category,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String sortParam) {
        String normalizedCategory = normalizeOptional(category);
        String normalizedSortParam = normalizeOptional(sortParam);

        boolean unfilteredHotList = normalizedCategory == null
                && minPrice == null
                && maxPrice == null
                && normalizedSortParam == null;

        if (unfilteredHotList) {
            List<ProductEntity> featuredProducts =
                    productRepository.findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus.ACTIVE);
            Map<String, InventoryItemEntity> inventoryBySku = loadInventoryMap(featuredProducts);
            List<ProductSummaryResponse> summaries = featuredProducts.stream()
                    .map(product -> toSummaryResponse(product, inventoryBySku.get(product.getSku())))
                    .sorted(POPULARITY_DESC_COMPARATOR)
                    .toList();

            CatalogPageResponse response = new CatalogPageResponse(
                    summaries,
                    summaries.size(),
                    null,
                    null,
                    null,
                    ProductSort.POPULARITY,
                    true);
            return BranchResult.of(ExecutionBranch.CATALOG_FAST_HOT_LIST, response);
        }

        validatePriceRange(minPrice, maxPrice);
        ProductSort resolvedSort = ProductSort.fromString(normalizedSortParam);
        String upperCategory = normalizedCategory != null ? normalizedCategory.toUpperCase(Locale.ROOT) : null;

        Sort jpaSort = switch (resolvedSort) {
            case PRICE_ASC -> Sort.by(Sort.Order.asc("basePrice"), Sort.Order.asc("sku"));
            case PRICE_DESC -> Sort.by(Sort.Order.desc("basePrice"), Sort.Order.asc("sku"));
            case POPULARITY -> Sort.by(Sort.Order.desc("featured"), Sort.Order.asc("sku"));
        };

        List<ProductEntity> matchedProducts = productRepository.findFilteredProducts(
                ProductStatus.ACTIVE,
                upperCategory,
                minPrice,
                maxPrice,
                jpaSort);

        Map<String, InventoryItemEntity> inventoryBySku = loadInventoryMap(matchedProducts);
        Comparator<ProductSummaryResponse> summaryComparator = switch (resolvedSort) {
            case PRICE_ASC -> PRICE_ASC_COMPARATOR;
            case PRICE_DESC -> PRICE_DESC_COMPARATOR;
            case POPULARITY -> POPULARITY_DESC_COMPARATOR;
        };

        List<ProductSummaryResponse> items = matchedProducts.stream()
                .map(product -> toSummaryResponse(product, inventoryBySku.get(product.getSku())))
                .sorted(summaryComparator)
                .toList();

        CatalogPageResponse response = new CatalogPageResponse(
                items,
                items.size(),
                upperCategory,
                minPrice,
                maxPrice,
                resolvedSort,
                false);
        return BranchResult.of(ExecutionBranch.CATALOG_FILTERED_SORTED, response);
    }

    public BranchResult<ProductDetailResponse> getProductBySku(String rawSku) {
        String normalizedSku = normalizeOptional(rawSku);
        if (normalizedSku == null) {
            throw productNotFound("");
        }

        ProductEntity product = productRepository.findBySku(normalizedSku)
                .orElseThrow(() -> productNotFound(normalizedSku));

        InventoryItemEntity inventory = inventoryRepository.findBySku(product.getSku()).orElse(null);
        int availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        boolean lowStock = inventory == null || inventory.isLowStock();
        int popularityScore = computePopularityScore(product, inventory);
        com.example.aotcache.contract.ProductStatus contractStatus = toContractStatus(product.getStatus());

        if (product.getStatus() == ProductStatus.DISCONTINUED) {
            ProductDetailResponse detail = new ProductDetailResponse(
                    product.getSku(),
                    product.getName(),
                    product.getDescription(),
                    product.getCategory(),
                    product.getBasePrice(),
                    contractStatus,
                    product.isFeatured(),
                    popularityScore,
                    availableStock,
                    lowStock,
                    product.getReplacementSkus());
            return BranchResult.of(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, detail);
        }

        ProductDetailResponse detail = new ProductDetailResponse(
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getBasePrice(),
                contractStatus,
                product.isFeatured(),
                popularityScore,
                availableStock,
                lowStock,
                List.of());
        return BranchResult.of(ExecutionBranch.PRODUCT_DETAIL_ACTIVE, detail);
    }

    private Map<String, InventoryItemEntity> loadInventoryMap(List<ProductEntity> products) {
        if (products.isEmpty()) {
            return Map.of();
        }
        List<String> skus = products.stream().map(ProductEntity::getSku).toList();
        return inventoryRepository.findBySkuIn(skus).stream()
                .collect(Collectors.toMap(
                        InventoryItemEntity::getSku,
                        Function.identity(),
                        (first, second) -> first));
    }

    private static ProductSummaryResponse toSummaryResponse(
            ProductEntity product,
            InventoryItemEntity inventory) {
        int availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        int popularityScore = computePopularityScore(product, inventory);
        return new ProductSummaryResponse(
                product.getSku(),
                product.getName(),
                product.getCategory(),
                product.getBasePrice(),
                toContractStatus(product.getStatus()),
                product.isFeatured(),
                popularityScore,
                availableStock);
    }

    static int computePopularityScore(ProductEntity product, InventoryItemEntity inventory) {
        if (product.getStatus() == ProductStatus.DISCONTINUED) {
            return 10 + Math.floorMod(product.getSku().hashCode(), 15);
        }
        int base = product.isFeatured() ? 75 : 35;
        int reservedSignal = inventory != null ? Math.min(15, inventory.getReservedQuantity() * 2) : 0;
        int skuSpread = Math.floorMod(product.getSku().hashCode(), 11);
        return Math.min(100, base + reservedSignal + skuSpread);
    }

    private static com.example.aotcache.contract.ProductStatus toContractStatus(ProductStatus domainStatus) {
        return switch (domainStatus) {
            case ACTIVE -> com.example.aotcache.contract.ProductStatus.ACTIVE;
            case DISCONTINUED -> com.example.aotcache.contract.ProductStatus.DISCONTINUED;
        };
    }

    private static void validatePriceRange(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice != null && minPrice.signum() < 0) {
            throw new IllegalArgumentException("minPrice must not be negative");
        }
        if (maxPrice != null && maxPrice.signum() < 0) {
            throw new IllegalArgumentException("maxPrice must not be negative");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice must be less than or equal to maxPrice");
        }
    }

    private static BranchBusinessException productNotFound(String sku) {
        return new BranchBusinessException(
                ExecutionBranch.PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Product with SKU '" + sku + "' was not found",
                Map.of("sku", sku));
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
