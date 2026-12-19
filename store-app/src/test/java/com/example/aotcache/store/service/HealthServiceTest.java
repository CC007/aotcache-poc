package com.example.aotcache.store.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.aotcache.store.config.StoreDatabaseProperties;
import java.lang.management.RuntimeMXBean;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class HealthServiceTest {

    private static final StoreDatabaseProperties DEFAULT_DB_PROPS =
            new StoreDatabaseProperties("/tmp/store-db");

    @Test
    void extractsAotCacheOutputFlagAsInactiveRecordingMode() {
        var recordFlags = List.of(
                "-Xmx512m",
                "-XX:AOTCacheOutput=/workspace/build/aot/store-app.aot",
                "-Dnet.bytebuddy.experimental=true");

        var extracted = HealthService.extractJvmAotArguments(recordFlags);

        assertThat(extracted).containsExactly("-XX:AOTCacheOutput=/workspace/build/aot/store-app.aot");
        assertThat(HealthService.determineAotCacheActive(extracted)).isFalse();
    }

    @Test
    void marksAotCacheActiveWhenAotCacheArchivePathIsConfiguredAndNotDisabled() {
        var activeFlags = List.of(
                "-Xms256m",
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=on");

        var extracted = HealthService.extractJvmAotArguments(activeFlags);

        assertThat(extracted).containsExactly(
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=on");
        assertThat(HealthService.determineAotCacheActive(extracted)).isTrue();
    }

    @Test
    void marksAotCacheInactiveWhenAotModeIsExplicitlyOffOrUnconfigured() {
        var disabledFlags = List.of(
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=off");

        assertThat(HealthService.determineAotCacheActive(HealthService.extractJvmAotArguments(disabledFlags)))
                .isFalse();
        assertThat(HealthService.extractJvmAotArguments(List.of("-Xmx256m", "   "))).isEmpty();
        assertThat(HealthService.determineAotCacheActive(List.of())).isFalse();
    }

    @Test
    void buildsUpHealthMetadataResponseWithStartupTimestampsDatabaseMetadataAndAotFlags() throws Exception {
        var healthyDataSource = mock(DataSource.class);
        var validConnection = mock(Connection.class);
        when(healthyDataSource.getConnection()).thenReturn(validConnection);
        when(validConnection.isClosed()).thenReturn(false);
        when(validConnection.isValid(2)).thenReturn(true);

        var runtimeMxBean = mock(RuntimeMXBean.class);
        when(runtimeMxBean.getStartTime()).thenReturn(1_740_000_000_000L);
        when(runtimeMxBean.getInputArguments()).thenReturn(List.of(
                "-Xmx512m",
                "-XX:AOTCache=/tmp/store-app.aot"));

        var service = new HealthService(
                healthyDataSource,
                DEFAULT_DB_PROPS,
                "jdbc:h2:file:/tmp/store-db/retail;AUTO_SERVER=FALSE",
                "org.h2.Driver",
                runtimeMxBean,
                123_456_789L);
        service.onApplicationReady();

        var up = service.checkHealth();
        assertThat(up.status()).isEqualTo("UP");
        assertThat(up.startupEpochMillis()).isEqualTo(1_740_000_000_000L);
        assertThat(up.startupNanoTime()).isEqualTo(123_456_789L);
        assertThat(up.readyEpochMillis()).isGreaterThanOrEqualTo(up.startupEpochMillis());
        assertThat(up.javaVersion()).isNotBlank();
        assertThat(up.databaseUrl()).isEqualTo("jdbc:h2:file:/tmp/store-db/retail;AUTO_SERVER=FALSE");
        assertThat(up.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(up.aotCacheActive()).isTrue();
        assertThat(up.jvmAotArguments()).containsExactly("-XX:AOTCache=/tmp/store-app.aot");
        assertThat(service.getDatabaseProperties()).isEqualTo(DEFAULT_DB_PROPS);
        assertThat(service.getConfiguredJdbcUrl()).isEqualTo("jdbc:h2:file:/tmp/store-db/retail;AUTO_SERVER=FALSE");
        assertThat(service.getConfiguredDriverClassName()).isEqualTo("org.h2.Driver");
    }

    @Test
    void derivesDefaultFileJdbcUrlFromStoreDatabasePropertiesWhenExplicitJdbcUrlIsBlank() throws Exception {
        var healthyDataSource = mock(DataSource.class);
        var validConnection = mock(Connection.class);
        when(healthyDataSource.getConnection()).thenReturn(validConnection);
        when(validConnection.isClosed()).thenReturn(false);
        when(validConnection.isValid(2)).thenReturn(true);

        var runtimeMxBean = mock(RuntimeMXBean.class);
        when(runtimeMxBean.getStartTime()).thenReturn(1_740_000_000_000L);
        when(runtimeMxBean.getInputArguments()).thenReturn(List.of());

        var service = new HealthService(
                healthyDataSource,
                DEFAULT_DB_PROPS,
                "",
                "org.h2.Driver",
                runtimeMxBean,
                987_654_321L);

        assertThat(service.checkHealth().databaseUrl())
                .isEqualTo("jdbc:h2:file:" + DEFAULT_DB_PROPS.resolveDirectory().resolve("retail") + ";AUTO_SERVER=FALSE");
    }

    @Test
    void buildsDownHealthMetadataResponseWhenDataSourceConnectionFails() throws Exception {
        var runtimeMxBean = mock(RuntimeMXBean.class);
        when(runtimeMxBean.getStartTime()).thenReturn(1_740_000_000_000L);
        when(runtimeMxBean.getInputArguments()).thenReturn(List.of("-Xmx512m"));

        var failingDataSource = mock(DataSource.class);
        when(failingDataSource.getConnection()).thenThrow(new SQLException("Connection refused"));
        var failingService = new HealthService(
                failingDataSource,
                DEFAULT_DB_PROPS,
                "jdbc:h2:file:/tmp/store-db/retail",
                "org.h2.Driver",
                runtimeMxBean,
                123_456_789L);

        assertThat(failingService.checkHealth().status()).isEqualTo("DOWN");
    }
}
