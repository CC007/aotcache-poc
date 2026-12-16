package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<ProductEntity, String> {

    Optional<ProductEntity> findBySku(String sku);

    List<ProductEntity> findBySkuIn(Collection<String> skus);

    List<ProductEntity> findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus status);

    List<ProductEntity> findByFeaturedTrueAndStatus(ProductStatus status, Pageable pageable);

    long countByStatus(ProductStatus status);

    long countByFeaturedTrueAndStatus(ProductStatus status);

    @Query("""
            SELECT p FROM ProductEntity p
            WHERE p.status = :status
              AND (:category IS NULL OR p.category = :category)
              AND (:minPrice IS NULL OR p.basePrice >= :minPrice)
              AND (:maxPrice IS NULL OR p.basePrice <= :maxPrice)
            """)
    List<ProductEntity> findFilteredProducts(
            @Param("status") ProductStatus status,
            @Param("category") String category,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Sort sort);

    @Query("""
            SELECT p FROM ProductEntity p
            WHERE p.status = :status
              AND (:category IS NULL OR p.category = :category)
              AND (:minPrice IS NULL OR p.basePrice >= :minPrice)
              AND (:maxPrice IS NULL OR p.basePrice <= :maxPrice)
            """)
    List<ProductEntity> findFilteredProducts(
            @Param("status") ProductStatus status,
            @Param("category") String category,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable);
}
