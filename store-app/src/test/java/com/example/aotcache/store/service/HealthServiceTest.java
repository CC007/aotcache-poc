package com.example.aotcache.store.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.management.RuntimeMXBean;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class HealthServiceTest {

    @Test
    void extractsJvmAotArgumentsAndDeterminesActiveAotCacheConsumption() {
        var recordFlags = List.of(
                "-Xmx512m",
                "-XX:AOTCacheOutput=/workspace/build/aot/store-app.aot",
                "-Dnet.bytebuddy.experimental=true");
        var extractedRecord = HealthService.extractJvmAotArguments(recordFlags);
        assertThat(extractedRecord).containsExactly("-XX:AOTCacheOutput=/workspace/build/aot/store-app.aot");
        assertThat(HealthService.determineAotCacheActive(extractedRecord)).isFalse();

        var activeFlags = List.of(
                "-Xms256m",
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=on");
        var extractedActive = HealthService.extractJvmAotArguments(activeFlags);
        assertThat(extractedActive).containsExactly(
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=on");
        assertThat(HealthService.determineAotCacheActive(extractedActive)).isTrue();

        var requiredFlags = List.of(
                "-XX:AOTMode=required",
                "-XX:AOTCache=/workspace/build/aot/store-app.aot");
        var extractedRequired = HealthService.extractJvmAotArguments(requiredFlags);
        assertThat(extractedRequired).containsExactly(
                "-XX:AOTMode=required",
                "-XX:AOTCache=/workspace/build/aot/store-app.aot");
        assertThat(HealthService.determineAotCacheActive(extractedRequired)).isTrue();

        var disabledFlags = List.of(
                "-XX:AOTCache=/workspace/build/aot/store-app.aot",
                "-XX:AOTMode=off");
        assertThat(HealthService.determineAotCacheActive(HealthService.extractJvmAotArguments(disabledFlags)))
                .isFalse();

        assertThat(HealthService.extractJvmAotArguments(List.of("-Xmx256m"))).isEmpty();
        assertThat(HealthService.determineAotCacheActive(List.of())).isFalse();
    }

    @Test
    void buildsUpHealthMetadataResponseWhenDataSourceConnectionIsValid() throws Exception {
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
                "jdbc:h2:file:/tmp/db/retail",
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
        assertThat(up.databaseUrl()).isEqualTo("jdbc:h2:file:/tmp/db/retail");
        assertThat(up.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(up.aotCacheActive()).isTrue();
        assertThat(up.jvmAotArguments()).containsExactly("-XX:AOTCache=/tmp/store-app.aot");
        assertThat(service.getConfiguredJdbcUrl()).isEqualTo("jdbc:h2:file:/tmp/db/retail");
        assertThat(service.getConfiguredDriverClassName()).isEqualTo("org.h2.Driver");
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
                "jdbc:h2:file:/tmp/db/retail",
                "org.h2.Driver",
                runtimeMxBean,
                123_456_789L);

        assertThat(failingService.checkHealth().status()).isEqualTo("DOWN");
    }
}
