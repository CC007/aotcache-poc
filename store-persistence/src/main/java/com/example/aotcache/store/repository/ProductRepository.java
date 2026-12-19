package com.example.aotcache.store.repository;

import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.ProductEntity;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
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
            @Param("status") ProductStatus status,
            @Param("category") String category,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Sort sort);

    @Query("""
            select p from ProductEntity p
            where (:status is null or p.status = :status)
              and (:category is null or p.category = :category)
              and (:minPrice is null or p.unitPrice >= :minPrice)
              and (:maxPrice is null or p.unitPrice <= :maxPrice)
            """)
    Page<ProductEntity> findFilteredProductsPage(
            @Param("status") ProductStatus status,
            @Param("category") String category,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable);
}
