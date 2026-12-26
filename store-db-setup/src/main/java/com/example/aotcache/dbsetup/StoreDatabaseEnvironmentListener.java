package com.example.aotcache.dbsetup;

import java.util.Map;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.MapPropertySource;

/** Runs only for the standalone setup application, before its context or datasource exists. */
public class StoreDatabaseEnvironmentListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {
    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        if (!event.getSpringApplication().getAllSources().contains(StoreDatabasePreparerMain.class)) {
            return;
        }
        var environment = event.getEnvironment();
        var directory = environment.getRequiredProperty("store.db.dir");
        var url = environment.getRequiredProperty("spring.datasource.url");
        StoreDatabaseCleanup.clean(directory, url);
        if (url.startsWith("jdbc:sqlite:")
                && !environment.containsProperty("spring.datasource.hikari.connection-init-sql")) {
            environment.getPropertySources().addLast(new MapPropertySource(
                    "sqliteForeignKeys", Map.of("spring.datasource.hikari.connection-init-sql", "PRAGMA foreign_keys = ON")));
        }
    }
}
