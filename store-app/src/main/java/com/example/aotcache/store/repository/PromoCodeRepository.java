package com.example.aotcache.store.repository;

import com.example.aotcache.store.domain.PromoCodeEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromoCodeRepository extends JpaRepository<PromoCodeEntity, String> {

    Optional<PromoCodeEntity> findByCode(String code);

    Optional<PromoCodeEntity> findByCodeIgnoreCase(String code);
}
