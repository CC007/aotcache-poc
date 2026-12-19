package com.example.aotcache.dbsetup;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.example.aotcache.dbsetup.StoreDatabaseConfig.DEFAULT_H2_USERNAME;
import static com.example.aotcache.dbsetup.StoreDatabaseConfig.H2_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDatabaseConfig.H2_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDatabaseConfig.SQLITE_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDatabaseConfig.SQLITE_DRIVER_CLASS_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreDatabasePreparerMainTest {

    @Test
    void cliMainPreparesH2DatabaseViaApplicationYmlDefaultsAndReleasesFileLocks(@TempDir Path tempDir) throws Exception {
        var staleFile = tempDir.resolve("stale.txt");
        Files.writeString(staleFile, "stale", StandardCharsets.UTF_8);

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath()
        });

        assertThat(Files.exists(staleFile)).isFalse();
        assertThat(Files.exists(tempDir.resolve("retail.mv.db"))).isTrue();

        var h2Config = StoreDatabaseConfig.forH2Directory(tempDir);
        try (var conn = DriverManager.getConnection(
                h2Config.jdbcUrl(),
                h2Config.username(),
                h2Config.password())) {
            StoreDatabasePreparerTest.assertRelationalSchemaPresent(conn);
            StoreDatabasePreparerTest.assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void cliMainSupportsSqliteDatasourcePropertyOverrides(@TempDir Path tempDir) throws Exception {
        var staleFile = tempDir.resolve("stale-sqlite-marker.txt");
        Files.writeString(staleFile, "stale", StandardCharsets.UTF_8);

        var sqliteFile = tempDir.resolve("cli-retail.sqlite");
        var jdbcUrl = "jdbc:sqlite:" + sqliteFile.toAbsolutePath();

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath(),
            "--spring.datasource.url=" + jdbcUrl,
            "--spring.datasource.driver-class-name=" + SQLITE_DRIVER_CLASS_NAME,
            "--spring.datasource.username=",
            "--spring.datasource.password=",
            "--spring.jpa.database-platform=" + SQLITE_DIALECT_CLASS_NAME
        });

        assertThat(Files.exists(staleFile)).isFalse();
        assertThat(Files.exists(sqliteFile)).isTrue();
        try (var conn = DriverManager.getConnection(jdbcUrl)) {
            StoreDatabasePreparerTest.assertRelationalSchemaPresent(conn);
            StoreDatabasePreparerTest.assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void storeDatabaseConfigFactoriesResolveDialectsAndValidateJdbcUrl(@TempDir Path tempDir) {
        var defaultH2 = StoreDatabaseConfig.forH2Directory(tempDir);
        assertThat(defaultH2.dbDir()).isEqualTo(tempDir.toAbsolutePath().normalize());
        assertThat(defaultH2.driverClassName()).isEqualTo(H2_DRIVER_CLASS_NAME);
        assertThat(defaultH2.hibernateDialectClassName()).isEqualTo(H2_DIALECT_CLASS_NAME);
        assertThat(defaultH2.username()).isEqualTo(DEFAULT_H2_USERNAME);
        assertThat(defaultH2.password()).isEmpty();
        assertThat(defaultH2.isSqlite()).isFalse();

        var sqliteConfig = StoreDatabaseConfig.forSqliteDirectory(tempDir);
        assertThat(sqliteConfig.isSqlite()).isTrue();
        assertThat(sqliteConfig.driverClassName()).isEqualTo(SQLITE_DRIVER_CLASS_NAME);
        assertThat(sqliteConfig.hibernateDialectClassName()).isEqualTo(SQLITE_DIALECT_CLASS_NAME);
        assertThat(sqliteConfig.username()).isEmpty();

        assertThatThrownBy(() -> new StoreDatabaseConfig(tempDir, "   ", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoreDatabaseConfig(tempDir, "jdbc:unknown:mem", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
