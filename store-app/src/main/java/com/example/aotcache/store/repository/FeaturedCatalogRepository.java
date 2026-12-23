package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import java.math.BigDecimal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** App-specific featured catalog query, filtering before sorting and pagination. */
@org.springframework.stereotype.Repository
public interface FeaturedCatalogRepository extends Repository<ProductEntity, String> {

    @Query("""
            select p from ProductEntity p
            where p.featured = true and p.status = :status
              and (:category is null or p.category = :category)
              and (:minPrice is null or p.unitPrice >= :minPrice)
              and (:maxPrice is null or p.unitPrice <= :maxPrice)
            """)
    Page<ProductEntity> findFeaturedFilteredProducts(
            @Param("status") ProductStatus status,
            @Param("category") String category,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable);
}
