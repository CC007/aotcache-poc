package com.example.aotcache.store;

import com.example.aotcache.store.config.StoreDatabaseProperties;
import com.example.aotcache.store.config.StorePersistenceConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import(StorePersistenceConfig.class)
@EnableConfigurationProperties(StoreDatabaseProperties.class)
public class StoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(StoreApplication.class, args);
    }
}
