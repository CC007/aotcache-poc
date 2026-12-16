package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.CustomerOrderEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<CustomerOrderEntity, String> {

    @EntityGraph(attributePaths = "lines")
    Optional<CustomerOrderEntity> findWithLinesById(String id);

    @EntityGraph(attributePaths = "lines")
    Optional<CustomerOrderEntity> findByIdempotencyKey(String idempotencyKey);
}
