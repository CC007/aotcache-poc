package com.example.aotcache.store.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "store.db")
public record StoreDatabaseProperties(@DefaultValue(DEFAULT_DIR) String dir) {

    public static final String DEFAULT_DIR = "./build/data/store-db";

    public StoreDatabaseProperties {
        if (dir == null || dir.isBlank()) {
            dir = DEFAULT_DIR;
        }
    }

    public Path resolveDirectory() {
        return Path.of(dir).toAbsolutePath().normalize();
    }
}
