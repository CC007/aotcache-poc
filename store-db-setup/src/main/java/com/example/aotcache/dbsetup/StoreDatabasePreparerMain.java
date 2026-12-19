package com.example.aotcache.dbsetup;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductRepository;
import com.zaxxer.hikari.HikariConfig;
import java.nio.file.Path;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Non-web Spring Boot application that wipes stale database files in {@code store.db.dir},
 * auto-generates the JPA schema from {@code :store-persistence}'s {@code @Entity} definitions
 * ({@code spring.jpa.hibernate.ddl-auto=create}), deterministically seeds the retail fixtures, and
 * closes its context so all JDBC connections and file locks are released.
 */
@SpringBootApplication(proxyBeanMethods = false)
@EntityScan(basePackageClasses = ProductEntity.class)
@EnableJpaRepositories(basePackageClasses = ProductRepository.class)
public class StoreDatabasePreparerMain {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(StoreDatabasePreparerMain.class);
        app.setRegisterShutdownHook(false);
        try (ConfigurableApplicationContext ignored = app.run(args)) {
            // StoreSeedDataInitializer runs during context startup; closing the context shuts down
            // EntityManagerFactory and HikariDataSource cleanly.
        }
    }

    @Bean
    static BeanPostProcessor storeDatabaseDirectoryCleanerPostProcessor(
            @Value("${store.db.dir}") String dbDir,
            @Value("${spring.datasource.url}") String jdbcUrl) {
        return new BeanPostProcessor() {
            private boolean cleaned;

            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
                if (!cleaned && bean instanceof HikariConfig) {
                    cleaned = true;
                    StoreDatabasePreparer.cleanDatabaseDirectory(Path.of(dbDir));
                }
                if (bean instanceof HikariConfig hikariConfig && jdbcUrl.startsWith("jdbc:sqlite:")) {
                    String initSql = hikariConfig.getConnectionInitSql();
                    if (initSql == null || initSql.isBlank()) {
                        hikariConfig.setConnectionInitSql("PRAGMA foreign_keys = ON");
                    }
                }
                return bean;
            }
        };
    }
}
