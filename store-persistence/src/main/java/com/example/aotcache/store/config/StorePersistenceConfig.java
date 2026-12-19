package com.example.aotcache.store.config;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductRepository;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Shared persistence configuration anchoring JPA {@code @EntityScan} and Spring Data
 * {@code @EnableJpaRepositories} on {@code :store-persistence}'s domain and repository packages.
 */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = ProductEntity.class)
@EnableJpaRepositories(basePackageClasses = ProductRepository.class)
public class StorePersistenceConfig {
}
