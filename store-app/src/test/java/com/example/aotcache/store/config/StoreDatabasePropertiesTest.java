package com.example.aotcache.store.config;

import static com.example.aotcache.store.config.StoreDatabaseProperties.DEFAULT_DIR;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class StoreDatabasePropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesTestConfig.class);

    @Test
    void bindsDefaultDirectoryWhenUnset() {
        assertThat(StoreDatabaseProperties.class.isRecord()).isTrue();

        contextRunner.run(context -> {
            var props = context.getBean(StoreDatabaseProperties.class);
            assertThat(props.dir()).isEqualTo(DEFAULT_DIR);
            assertThat(props.resolveDirectory())
                    .isEqualTo(Path.of(DEFAULT_DIR).toAbsolutePath().normalize());
        });
    }

    @Test
    void fallsBackToDefaultDirectoryWhenBlank() {
        contextRunner
                .withPropertyValues("store.db.dir=   ")
                .run(context -> {
                    var props = context.getBean(StoreDatabaseProperties.class);
                    assertThat(props.dir()).isEqualTo(DEFAULT_DIR);
                });
    }

    @Test
    void bindsConfiguredStoreDbDirAndResolvesNormalizedPath() {
        contextRunner
                .withPropertyValues("store.db.dir=./custom-data/../custom-data/h2")
                .run(context -> {
                    var props = context.getBean(StoreDatabaseProperties.class);
                    assertThat(props.dir()).isEqualTo("./custom-data/../custom-data/h2");
                    assertThat(props.resolveDirectory())
                            .isEqualTo(Path.of("./custom-data/h2").toAbsolutePath().normalize());
                });
    }

    @Configuration
    @EnableConfigurationProperties(StoreDatabaseProperties.class)
    static class PropertiesTestConfig {}
}
