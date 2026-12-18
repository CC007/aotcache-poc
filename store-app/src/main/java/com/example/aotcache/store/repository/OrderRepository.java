package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.OrderEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderRepository extends JpaRepository<OrderEntity, String> {

    @EntityGraph(attributePaths = "items")
    Optional<OrderEntity> findWithItemsById(String id);

    @EntityGraph(attributePaths = "items")
    Optional<OrderEntity> findByIdempotencyKey(String idempotencyKey);
}
