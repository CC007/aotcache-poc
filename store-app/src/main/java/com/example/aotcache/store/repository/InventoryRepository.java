package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.InventoryItemEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface InventoryRepository extends JpaRepository<InventoryItemEntity, String> {

    Optional<InventoryItemEntity> findBySku(String sku);

    List<InventoryItemEntity> findBySkuIn(Collection<String> skus);

    @Query("select i from InventoryItemEntity i where i.availableQuantity <= i.lowStockThreshold order by i.sku asc")
    List<InventoryItemEntity> findLowStockItems();

    long countByAvailableQuantity(int availableQuantity);

    @Query("select count(i) from InventoryItemEntity i where i.availableQuantity > 0 and i.availableQuantity <= i.lowStockThreshold")
    long countLowStockNonZeroItems();

    @Query("select count(i) from InventoryItemEntity i where i.availableQuantity > i.lowStockThreshold")
    long countAmpleStockItems();
}
