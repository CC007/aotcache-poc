package com.example.aotcache.store.service;

import static com.example.aotcache.contract.ExecutionBranch.CATALOG_FAST_HOT_LIST;
import static com.example.aotcache.contract.ExecutionBranch.CATALOG_FILTERED_SORTED;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_DETAIL_ACTIVE;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ProductSort.POPULARITY;
import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;

import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductCatalogProjection;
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
import org.springframework.data.domain.PageRequest;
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

    private static final int MAX_PAGE_SIZE = 500;

    private static final Sort POPULARITY_JPA_SORT =
            Sort.by(Sort.Order.desc("popularityScore"), Sort.Order.asc("sku"));
    private static final Sort PRICE_ASC_JPA_SORT =
            Sort.by(Sort.Order.asc("unitPrice"), Sort.Order.asc("sku"));
    private static final Sort PRICE_DESC_JPA_SORT =
            Sort.by(Sort.Order.desc("unitPrice"), Sort.Order.asc("sku"));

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
            Boolean featuredOnly,
            String category,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String sortParam,
            Integer page,
            Integer size) {
        var normalizedCategory = normalizeOptional(category);
        var normalizedSortParam = normalizeOptional(sortParam);
        validatePagination(page, size);

        var unfilteredHotList = (featuredOnly == null || featuredOnly)
                && normalizedCategory == null
                && minPrice == null
                && maxPrice == null
                && normalizedSortParam == null;

        if (unfilteredHotList) {
            return browseFastHotList(page, size);
        }

        validatePriceRange(minPrice, maxPrice);
        var resolvedSort = ProductSort.fromString(normalizedSortParam);
        var upperCategory = normalizedCategory != null ? normalizedCategory.toUpperCase(Locale.ROOT) : null;
        var jpaSort = toJpaSort(resolvedSort);
        var summaryComparator = toSummaryComparator(resolvedSort);

        List<ProductEntity> matchedProducts;
        long totalElements;
        if (page != null || size != null) {
            var resolvedPage = page != null ? page : 0;
            var resolvedSize = size != null ? size : 20;
            var productPage = productRepository.findFilteredProductsPage(
                    ACTIVE,
                    upperCategory,
                    minPrice,
                    maxPrice,
                    PageRequest.of(resolvedPage, resolvedSize, jpaSort));
            matchedProducts = productPage.getContent();
            totalElements = productPage.getTotalElements();
        } else {
            matchedProducts = productRepository.findFilteredProducts(
                    ACTIVE,
                    upperCategory,
                    minPrice,
                    maxPrice,
                    jpaSort);
            totalElements = matchedProducts.size();
        }

        var inventoryBySku = loadInventoryMap(matchedProducts);
        var items = matchedProducts.stream()
                .map(product -> toSummaryResponse(product, inventoryBySku.get(product.getSku())))
                .sorted(summaryComparator)
                .toList();

        var response = new CatalogPageResponse(
                items,
                totalElements,
                upperCategory,
                minPrice,
                maxPrice,
                resolvedSort,
                false);
        return BranchResult.of(CATALOG_FILTERED_SORTED, response);
    }

    private BranchResult<CatalogPageResponse> browseFastHotList(Integer page, Integer size) {
        List<ProductCatalogProjection> featuredProjections;
        long totalElements;
        if (page != null || size != null) {
            var resolvedPage = page != null ? page : 0;
            var resolvedSize = size != null ? size : 20;
            var featuredPage = productRepository.findFeaturedCatalogProjectionsPage(
                    ACTIVE,
                    PageRequest.of(resolvedPage, resolvedSize));
            featuredProjections = featuredPage.getContent();
            totalElements = featuredPage.getTotalElements();
        } else {
            featuredProjections = productRepository.findFeaturedCatalogProjections(ACTIVE);
            totalElements = featuredProjections.size();
        }

        var summaries = featuredProjections.stream()
                .map(CatalogService::toSummaryResponse)
                .toList();

        var response = new CatalogPageResponse(
                summaries,
                totalElements,
                null,
                null,
                null,
                POPULARITY,
                true);
        return BranchResult.of(CATALOG_FAST_HOT_LIST, response);
    }

    public BranchResult<ProductDetailResponse> getProductBySku(String rawSku) {
        var normalizedSku = normalizeOptional(rawSku);
        if (normalizedSku == null) {
            throw productNotFound("");
        }

        var product = productRepository.findBySku(normalizedSku)
                .orElseThrow(() -> productNotFound(normalizedSku));

        var inventory = inventoryRepository.findBySku(product.getSku()).orElse(null);
        var availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        var lowStock = inventory == null || inventory.isLowStock();

        if (product.getStatus() == DISCONTINUED) {
            var detail = new ProductDetailResponse(
                    product.getSku(),
                    product.getName(),
                    product.getDescription(),
                    product.getCategory(),
                    product.getUnitPrice(),
                    toWireProductStatus(product.getStatus()),
                    product.isFeatured(),
                    product.getPopularityScore(),
                    availableStock,
                    lowStock,
                    product.getReplacementSkus());
            return BranchResult.of(PRODUCT_DETAIL_DISCONTINUED, detail);
        }

        var detail = new ProductDetailResponse(
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getUnitPrice(),
                toWireProductStatus(product.getStatus()),
                product.isFeatured(),
                product.getPopularityScore(),
                availableStock,
                lowStock,
                List.of());
        return BranchResult.of(PRODUCT_DETAIL_ACTIVE, detail);
    }

    private Map<String, InventoryItemEntity> loadInventoryMap(List<ProductEntity> products) {
        if (products.isEmpty()) {
            return Map.of();
        }
        var skus = products.stream().map(ProductEntity::getSku).toList();
        return inventoryRepository.findBySkuIn(skus).stream()
                .collect(Collectors.toMap(
                        InventoryItemEntity::getSku,
                        Function.identity(),
                        (first, second) -> first));
    }

    private static ProductSummaryResponse toSummaryResponse(ProductCatalogProjection projection) {
        return new ProductSummaryResponse(
                projection.sku(),
                projection.name(),
                projection.category(),
                projection.unitPrice(),
                toWireProductStatus(projection.status()),
                projection.featured(),
                projection.popularityScore(),
                projection.availableQuantity());
    }

    private static ProductSummaryResponse toSummaryResponse(
            ProductEntity product,
            InventoryItemEntity inventory) {
        var availableStock = inventory != null ? inventory.getAvailableQuantity() : 0;
        return new ProductSummaryResponse(
                product.getSku(),
                product.getName(),
                product.getCategory(),
                product.getUnitPrice(),
                toWireProductStatus(product.getStatus()),
                product.isFeatured(),
                product.getPopularityScore(),
                availableStock);
    }

    private static com.example.aotcache.contract.ProductStatus toWireProductStatus(ProductStatus status) {
        return switch (status) {
            case ACTIVE -> com.example.aotcache.contract.ProductStatus.ACTIVE;
            case DISCONTINUED -> com.example.aotcache.contract.ProductStatus.DISCONTINUED;
        };
    }

    private static Sort toJpaSort(ProductSort sort) {
        return switch (sort) {
            case PRICE_ASC -> PRICE_ASC_JPA_SORT;
            case PRICE_DESC -> PRICE_DESC_JPA_SORT;
            case POPULARITY -> POPULARITY_JPA_SORT;
        };
    }

    private static Comparator<ProductSummaryResponse> toSummaryComparator(ProductSort sort) {
        return switch (sort) {
            case PRICE_ASC -> PRICE_ASC_COMPARATOR;
            case PRICE_DESC -> PRICE_DESC_COMPARATOR;
            case POPULARITY -> POPULARITY_DESC_COMPARATOR;
        };
    }

    private static void validatePagination(Integer page, Integer size) {
        if (page != null && page < 0) {
            throw new IllegalArgumentException("page must not be negative");
        }
        if (size != null && (size <= 0 || size > MAX_PAGE_SIZE)) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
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
                PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Product with SKU '" + sku + "' was not found",
                Map.of("sku", sku));
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        var trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
