package com.example.aotcache.store.config;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductRepository;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Registers JPA entity and repository scanning for {@code :store-persistence} separately from
 * {@code @SpringBootApplication} so {@code @WebMvcTest} slices remain pure web tests without
 * requiring an active JPA {@code EntityManagerFactory}.
 */
@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = ProductEntity.class)
@EnableJpaRepositories(basePackageClasses = ProductRepository.class)
public class StoreJpaConfig {
}
