package com.example.aotcache.store;

import com.example.aotcache.store.config.StoreDatabaseProperties;
import com.example.aotcache.store.seed.StoreDatabasePreparer;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(StoreDatabaseProperties.class)
public class StoreApplication {

    public static void main(String[] args) {
        if (args != null && Arrays.asList(args).contains(StoreDatabasePreparer.PREPARE_DB_ARG)) {
            StoreDatabasePreparer.main(args);
            return;
        }
        SpringApplication.run(StoreApplication.class, args);
    }
}
