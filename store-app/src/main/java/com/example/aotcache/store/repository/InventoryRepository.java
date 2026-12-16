package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.InventoryItemEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InventoryRepository extends JpaRepository<InventoryItemEntity, String> {

    Optional<InventoryItemEntity> findBySku(String sku);

    List<InventoryItemEntity> findBySkuIn(Collection<String> skus);

    List<InventoryItemEntity> findByAvailableQuantityEqualsOrderBySkuAsc(int availableQuantity);

    @Query("SELECT i FROM InventoryItemEntity i WHERE i.availableQuantity <= i.lowStockThreshold ORDER BY i.sku ASC")
    List<InventoryItemEntity> findLowStockItems();

    @Query("SELECT i FROM InventoryItemEntity i WHERE i.availableQuantity > i.lowStockThreshold ORDER BY i.sku ASC")
    List<InventoryItemEntity> findHealthyStockItems();
}
