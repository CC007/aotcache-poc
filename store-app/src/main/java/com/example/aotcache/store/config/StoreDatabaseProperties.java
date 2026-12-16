package com.example.aotcache.store.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "store.db")
public class StoreDatabaseProperties {

    public static final String DEFAULT_DIR = "./build/data/store-db";

    private String dir = DEFAULT_DIR;
    private boolean cleanOnStartup = true;
    private boolean seedOnStartup = true;

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir;
    }

    public boolean isCleanOnStartup() {
        return cleanOnStartup;
    }

    public void setCleanOnStartup(boolean cleanOnStartup) {
        this.cleanOnStartup = cleanOnStartup;
    }

    public boolean isSeedOnStartup() {
        return seedOnStartup;
    }

    public void setSeedOnStartup(boolean seedOnStartup) {
        this.seedOnStartup = seedOnStartup;
    }

    public Path resolveDirectory() {
        return Path.of(dir).toAbsolutePath().normalize();
    }
}
