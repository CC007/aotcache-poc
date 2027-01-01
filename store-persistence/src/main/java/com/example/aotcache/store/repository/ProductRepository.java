package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductRepository extends JpaRepository<ProductEntity, String> {

    Optional<ProductEntity> findBySku(String sku);

    List<ProductEntity> findBySkuIn(Collection<String> skus);

    List<ProductEntity> findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus status);

    Page<ProductEntity> findByFeaturedTrueAndStatus(ProductStatus status, Pageable pageable);

    @Query("""
            select new com.example.aotcache.store.repository.ProductCatalogProjection(
                p.sku,
                p.name,
                p.category,
                p.unitPrice,
                p.status,
                p.featured,
                p.popularityScore,
                coalesce(i.availableQuantity, 0)
            )
            from ProductEntity p
            left join InventoryItemEntity i on i.sku = p.sku
            where p.featured = true and p.status = :status
            order by p.popularityScore desc, p.sku asc
            """)
    List<ProductCatalogProjection> findFeaturedCatalogProjections(@Param("status") ProductStatus status);

    @Query(
            value = """
                    select new com.example.aotcache.store.repository.ProductCatalogProjection(
                        p.sku,
                        p.name,
                        p.category,
                        p.unitPrice,
                        p.status,
                        p.featured,
                        p.popularityScore,
                        coalesce(i.availableQuantity, 0)
                    )
                    from ProductEntity p
                    left join InventoryItemEntity i on i.sku = p.sku
                    where p.featured = true and p.status = :status
                    order by p.popularityScore desc, p.sku asc
                    """,
            countQuery = """
                    select count(p)
                    from ProductEntity p
                    where p.featured = true and p.status = :status
                    """)
    Page<ProductCatalogProjection> findFeaturedCatalogProjectionsPage(
            @Param("status") ProductStatus status,
            Pageable pageable);

    @Query("""
            select p from ProductEntity p
            where p.featured = true and p.status = :status
              and (:category is null or p.category = :category)
              and (:minPrice is null or p.unitPrice >= :minPrice)
              and (:maxPrice is null or p.unitPrice <= :maxPrice)
            """)
    Page<ProductEntity> findFeaturedFilteredProducts(
            @Param("status") ProductStatus status,
            @Param("category") @Nullable String category,
            @Param("minPrice") @Nullable BigDecimal minPrice,
            @Param("maxPrice") @Nullable BigDecimal maxPrice,
            Pageable pageable);

    long countByFeaturedTrueAndStatus(ProductStatus status);

    long countByStatus(ProductStatus status);

    @Query("""
            select p from ProductEntity p
            where (:status is null or p.status = :status)
              and (:category is null or p.category = :category)
              and (:minPrice is null or p.unitPrice >= :minPrice)
              and (:maxPrice is null or p.unitPrice <= :maxPrice)
            """)
    List<ProductEntity> findFilteredProducts(
            @Param("status") @Nullable ProductStatus status,
            @Param("category") @Nullable String category,
            @Param("minPrice") @Nullable BigDecimal minPrice,
            @Param("maxPrice") @Nullable BigDecimal maxPrice,
            Sort sort);

    @Query("""
            select p from ProductEntity p
            where (:status is null or p.status = :status)
              and (:category is null or p.category = :category)
              and (:minPrice is null or p.unitPrice >= :minPrice)
              and (:maxPrice is null or p.unitPrice <= :maxPrice)
            """)
    Page<ProductEntity> findFilteredProductsPage(
            @Param("status") @Nullable ProductStatus status,
            @Param("category") @Nullable String category,
            @Param("minPrice") @Nullable BigDecimal minPrice,
            @Param("maxPrice") @Nullable BigDecimal maxPrice,
            Pageable pageable);
}
