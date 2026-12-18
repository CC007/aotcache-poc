package com.example.aotcache.store.service;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.HealthMetadataResponse;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.sql.Connection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * Collects JVM startup timestamps, Java/Leyden AOT arguments, and datasource readiness state
 * for {@code GET /api/health}.
 */
@Service
public class HealthService {

    private static final Logger log = LoggerFactory.getLogger(HealthService.class);
    private static final long STARTUP_NANO_SNAPSHOT = System.nanoTime();

    private final DataSource dataSource;
    private final String configuredJdbcUrl;
    private final String configuredDriverClassName;
    private final long startupEpochMillis;
    private final long startupNanoTime;
    private final String javaVersion;
    private final List<String> jvmAotArguments;
    private final boolean aotCacheActive;
    private final AtomicLong readyEpochMillis = new AtomicLong(0L);

    @Autowired
    public HealthService(DataSource dataSource, Environment environment) {
        this(
                dataSource,
                environment.getProperty("spring.datasource.url", ""),
                environment.getProperty("spring.datasource.driver-class-name", ""),
                ManagementFactory.getRuntimeMXBean());
    }

    HealthService(
            DataSource dataSource,
            String configuredJdbcUrl,
            String configuredDriverClassName,
            RuntimeMXBean runtimeMxBean) {
        this.dataSource = requireNonNull(dataSource, "dataSource");
        this.configuredJdbcUrl = configuredJdbcUrl != null ? configuredJdbcUrl : "";
        this.configuredDriverClassName = configuredDriverClassName != null ? configuredDriverClassName : "";
        this.startupEpochMillis = runtimeMxBean.getStartTime();
        this.startupNanoTime = STARTUP_NANO_SNAPSHOT;
        this.javaVersion = System.getProperty("java.version", Runtime.version().toString());
        this.jvmAotArguments = extractJvmAotArguments(runtimeMxBean.getInputArguments());
        this.aotCacheActive = determineAotCacheActive(this.jvmAotArguments);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        long readyAt = Math.max(startupEpochMillis, System.currentTimeMillis());
        readyEpochMillis.compareAndSet(0L, readyAt);
        log.info(
                "Store application ready at {} (startupEpochMillis={}, driver={}, url={}, aotCacheActive={}, aotArgs={})",
                readyAt,
                startupEpochMillis,
                configuredDriverClassName,
                configuredJdbcUrl,
                aotCacheActive,
                jvmAotArguments);
    }

    public HealthMetadataResponse checkHealth() {
        boolean dbHealthy = isDatabaseHealthy();
        long resolvedReadyMillis = readyEpochMillis.get();
        if (resolvedReadyMillis == 0L) {
            resolvedReadyMillis = Math.max(startupEpochMillis, System.currentTimeMillis());
        }
        return new HealthMetadataResponse(
                dbHealthy ? "UP" : "DOWN",
                startupEpochMillis,
                startupNanoTime,
                resolvedReadyMillis,
                javaVersion,
                configuredJdbcUrl.isBlank() ? null : configuredJdbcUrl,
                configuredDriverClassName.isBlank() ? null : configuredDriverClassName,
                aotCacheActive,
                jvmAotArguments);
    }

    public String getConfiguredJdbcUrl() {
        return configuredJdbcUrl;
    }

    public String getConfiguredDriverClassName() {
        return configuredDriverClassName;
    }

    private boolean isDatabaseHealthy() {
        try (Connection connection = dataSource.getConnection()) {
            return connection != null && !connection.isClosed() && connection.isValid(2);
        } catch (Exception ex) {
            log.warn("Database readiness check failed for {}: {}", configuredJdbcUrl, ex.getMessage());
            return false;
        }
    }

    public static List<String> extractJvmAotArguments(List<String> inputArguments) {
        if (inputArguments == null || inputArguments.isEmpty()) {
            return List.of();
        }
        return inputArguments.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(arg -> arg.startsWith("-XX:AOT")
                        || arg.startsWith("-XX:+AOT")
                        || arg.startsWith("-XX:-AOT"))
                .toList();
    }

    public static boolean determineAotCacheActive(List<String> jvmAotArguments) {
        if (jvmAotArguments == null || jvmAotArguments.isEmpty()) {
            return false;
        }
        boolean hasAotCachePath = false;
        for (String arg : jvmAotArguments) {
            if (arg == null) {
                continue;
            }
            if (arg.equals("-XX:AOTMode=off")
                    || arg.equals("-XX:AOTMode=record")
                    || arg.equals("-XX:AOTMode=create")) {
                return false;
            }
            if (arg.startsWith("-XX:AOTCache=") && arg.length() > "-XX:AOTCache=".length()) {
                hasAotCachePath = true;
            }
        }
        return hasAotCachePath;
    }
}
