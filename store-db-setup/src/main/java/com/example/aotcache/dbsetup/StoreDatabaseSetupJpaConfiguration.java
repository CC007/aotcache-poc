package com.example.aotcache.dbsetup;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Minimal non-web Spring Boot JPA configuration scanning {@code :store-persistence}'s
 * {@code @Entity} and {@code @Repository} definitions so Hibernate automatically generates the
 * relational schema ({@code ddl-auto=create}) and Spring Data JPA persists deterministic seed
 * entities.
 */
@SpringBootConfiguration(proxyBeanMethods = false)
@ImportAutoConfiguration({
    DataSourceAutoConfiguration.class,
    DataSourceTransactionManagerAutoConfiguration.class,
    HibernateJpaAutoConfiguration.class,
    TransactionAutoConfiguration.class
})
@EntityScan(basePackageClasses = ProductEntity.class)
@EnableJpaRepositories(basePackageClasses = ProductRepository.class)
class StoreDatabaseSetupJpaConfiguration {

    @Bean
    StoreSeedDataInitializer storeSeedDataInitializer(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            OrderRepository orderRepository) {
        return new StoreSeedDataInitializer(
                productRepository,
                inventoryRepository,
                promoCodeRepository,
                orderRepository);
    }
}
