package com.example.aotcache.store.persistence;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository
        extends JpaRepository<ProductEntity, String>, JpaSpecificationExecutor<ProductEntity> {

    @Query("""
            SELECT p FROM ProductEntity p
            WHERE p.active = true AND p.featured = true
            ORDER BY p.popularityScore DESC, p.sku ASC
            """)
    List<ProductEntity> findHotFeaturedProducts(Pageable pageable);
}
