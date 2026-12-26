package com.example.aotcache.dbsetup;

import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Standalone setup application; its environment listener cleans files before datasource initialization. */
@SpringBootApplication
@EntityScan(basePackageClasses = ProductEntity.class)
@EnableJpaRepositories(basePackageClasses = ProductRepository.class)
public class StoreDatabasePreparerMain {
    public static void main(String[] args) {
        var app = new SpringApplication(StoreDatabasePreparerMain.class);
        app.setRegisterShutdownHook(false);
        try (var ignored = app.run(args)) {
            // Closing the context releases JDBC connections and file locks.
        }
    }
}
