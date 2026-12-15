package com.example.aotcache.store;

import com.example.aotcache.store.config.CleanFileDatabaseInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class StoreApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(StoreApplication.class);
        app.addInitializers(new CleanFileDatabaseInitializer());
        app.run(args);
    }
}
