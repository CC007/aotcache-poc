package com.example.aotcache.store.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

import static java.util.Objects.requireNonNull;

@ConfigurationProperties(prefix = "store.db")
public class StoreDatabaseProperties {

    public static final String DEFAULT_DIR = "./build/data/store-db";

    private String dir = DEFAULT_DIR;

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = requireNonNull(dir, "dir");
    }

    public Path resolveDirectory() {
        return Path.of(dir).toAbsolutePath().normalize();
    }
}
