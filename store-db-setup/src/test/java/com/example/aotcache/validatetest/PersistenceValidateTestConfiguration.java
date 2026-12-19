package com.example.aotcache.validatetest;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductRepository;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Isolated test-only JPA configuration verifying that {@code spring.jpa.hibernate.ddl-auto=validate}
 * succeeds against databases prepared by {@code StoreDatabasePreparer} using the shared
 * {@code :store-persistence} entities and repositories (without scanning {@code StoreDatabasePreparerMain}
 * or depending on {@code :store-app}).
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
public class PersistenceValidateTestConfiguration {}
