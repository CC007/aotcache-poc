package com.example.aotcache.store.service;

import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.ProductCatalogResponse;
import com.example.aotcache.store.contract.ProductCategory;
import com.example.aotcache.store.contract.ProductDetailResponse;
import com.example.aotcache.store.contract.ProductSort;
import com.example.aotcache.store.contract.ProductSummaryResponse;
import com.example.aotcache.store.persistence.InventoryEntity;
import com.example.aotcache.store.persistence.InventoryRepository;
import com.example.aotcache.store.persistence.ProductEntity;
import com.example.aotcache.store.persistence.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {

    private static final int DEFAULT_HOT_LIMIT = 24;
    private static final int DEFAULT_FILTER_LIMIT = 50;

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;

    public CatalogService(ProductRepository productRepository, InventoryRepository inventoryRepository) {
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
    }

    @Transactional(readOnly = true)
    public BranchOutcome<ProductCatalogResponse> browseProducts(
            String categoryRaw,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String sortRaw,
            Integer limit
    ) {
        boolean hasFilterOrSort = (categoryRaw != null && !categoryRaw.isBlank())
                || minPrice != null
                || maxPrice != null
                || (sortRaw != null && !sortRaw.isBlank());

        if (!hasFilterOrSort) {
            int maxItems = sanitizeLimit(limit, DEFAULT_HOT_LIMIT);
            List<ProductSummaryResponse> hotItems = productRepository
                    .findHotFeaturedProducts(PageRequest.of(0, maxItems))
                    .stream()
                    .map(CatalogService::toSummary)
                    .toList();
            ExecutionBranch branch = ExecutionBranch.CATALOG_FAST_HOT_LIST;
            return new BranchOutcome<>(branch, new ProductCatalogResponse(hotItems, hotItems.size(), branch));
        }

        ProductCategory category = (categoryRaw != null && !categoryRaw.isBlank())
                ? ProductCategory.fromValue(categoryRaw)
                : null;
        ProductSort sortOption = ProductSort.fromValue(sortRaw);
        Sort springSort = switch (sortOption) {
            case PRICE_ASC -> Sort.by(Sort.Order.asc("price"), Sort.Order.asc("sku"));
            case PRICE_DESC -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("sku"));
            case POPULARITY -> Sort.by(Sort.Order.desc("popularityScore"), Sort.Order.asc("sku"));
        };

        Specification<ProductEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("active")));
            if (category != null) {
                predicates.add(cb.equal(root.get("category"), category));
            }
            if (minPrice != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("price"), minPrice));
            }
            if (maxPrice != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("price"), maxPrice));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        int maxItems = sanitizeLimit(limit, DEFAULT_FILTER_LIMIT);
        List<ProductSummaryResponse> filtered = productRepository
                .findAll(spec, PageRequest.of(0, maxItems, springSort))
                .getContent()
                .stream()
                .map(CatalogService::toSummary)
                .toList();

        ExecutionBranch branch = ExecutionBranch.CATALOG_FILTERED_SORTED;
        return new BranchOutcome<>(branch, new ProductCatalogResponse(filtered, filtered.size(), branch));
    }

    @Transactional(readOnly = true)
    public BranchOutcome<ProductDetailResponse> getProductBySku(String sku) {
        if (sku == null || sku.isBlank()) {
            throw new BranchHttpException(
                    HttpStatus.NOT_FOUND,
                    ExecutionBranch.PRODUCT_NOT_FOUND,
                    "Product SKU must not be blank");
        }
        String normalizedSku = sku.trim();
        ProductEntity product = productRepository.findById(normalizedSku)
                .orElseThrow(() -> new BranchHttpException(
                        HttpStatus.NOT_FOUND,
                        ExecutionBranch.PRODUCT_NOT_FOUND,
                        "Product not found for SKU: " + normalizedSku));

        InventoryEntity inventory = inventoryRepository.findById(normalizedSku).orElse(null);
        int available = inventory == null ? 0 : inventory.getAvailableStock();
        int reserved = inventory == null ? 0 : inventory.getReservedStock();

        ExecutionBranch branch = product.isActive()
                ? ExecutionBranch.PRODUCT_DETAIL_ACTIVE
                : ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;

        ProductDetailResponse detail = new ProductDetailResponse(
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getPrice(),
                product.isActive(),
                product.isDiscontinued(),
                available,
                reserved,
                product.getReplacementSkuList(),
                branch
        );
        return new BranchOutcome<>(branch, detail);
    }

    private static int sanitizeLimit(Integer limit, int defaultLimit) {
        if (limit == null || limit <= 0) {
            return defaultLimit;
        }
        return Math.min(limit, 250);
    }

    private static ProductSummaryResponse toSummary(ProductEntity entity) {
        return new ProductSummaryResponse(
                entity.getSku(),
                entity.getName(),
                entity.getCategory(),
                entity.getPrice(),
                entity.isActive(),
                entity.isFeatured(),
                entity.getPopularityScore()
        );
    }
}
