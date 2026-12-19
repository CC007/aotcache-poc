package com.example.aotcache.store.config;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "store.db")
public record StoreDatabaseProperties(@DefaultValue(DEFAULT_DIR) @Nullable String dir) {

    public static final String DEFAULT_DIR = "./build/data/store-db";

    @SuppressWarnings("Var")
    public StoreDatabaseProperties {
        if (dir == null || dir.isBlank()) {
            dir = DEFAULT_DIR;
        }
    }

    @Override
    public String dir() {
        return dir == null ? DEFAULT_DIR : dir;
    }

    public Path resolveDirectory() {
        return Path.of(dir()).toAbsolutePath().normalize();
    }
}
