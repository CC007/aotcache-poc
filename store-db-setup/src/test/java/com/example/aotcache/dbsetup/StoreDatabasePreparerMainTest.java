package com.example.aotcache.dbsetup;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreDatabasePreparerMainTest {

    @Test
    void cliMainPreparesH2DatabaseAndReleasesFileLocks(@TempDir Path tempDir) throws Exception {
        Path staleFile = tempDir.resolve("stale.txt");
        Files.writeString(staleFile, "stale", StandardCharsets.UTF_8);

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath()
        });

        assertThat(Files.exists(staleFile)).isFalse();
        assertThat(Files.exists(tempDir.resolve("retail.mv.db"))).isTrue();

        StoreDatabaseConfig h2Config = StoreDatabaseConfig.forH2Directory(tempDir);
        try (Connection conn = DriverManager.getConnection(
                h2Config.jdbcUrl(),
                h2Config.username(),
                h2Config.password())) {
            StoreDatabasePreparerTest.assertRelationalSchemaPresent(conn);
            StoreDatabasePreparerTest.assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void cliMainSupportsSqliteDatasourceOverrides(@TempDir Path tempDir) throws Exception {
        Path sqliteFile = tempDir.resolve("cli-retail.sqlite");
        String jdbcUrl = "jdbc:sqlite:" + sqliteFile.toAbsolutePath();

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath(),
            "--spring.datasource.url=" + jdbcUrl,
            "--spring.datasource.driver-class-name=org.sqlite.JDBC",
            "--spring.datasource.username=",
            "--spring.datasource.password="
        });

        assertThat(Files.exists(sqliteFile)).isTrue();
        try (Connection conn = DriverManager.getConnection(jdbcUrl)) {
            StoreDatabasePreparerTest.assertRelationalSchemaPresent(conn);
            StoreDatabasePreparerTest.assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void parseArgsResolvesDefaultsAndExplicitDatasourceFlags(@TempDir Path tempDir) {
        StoreDatabaseConfig defaultConfig = StoreDatabasePreparerMain.parseArgs(new String[] {
            "--store.db.dir=" + tempDir
        });
        assertThat(defaultConfig.dbDir()).isEqualTo(tempDir.toAbsolutePath().normalize());
        assertThat(defaultConfig.driverClassName()).isEqualTo(StoreDatabaseConfig.H2_DRIVER_CLASS_NAME);
        assertThat(defaultConfig.hibernateDialectClassName()).isEqualTo(StoreDatabaseConfig.H2_DIALECT_CLASS_NAME);
        assertThat(defaultConfig.username()).isEqualTo(StoreDatabaseConfig.DEFAULT_H2_USERNAME);
        assertThat(defaultConfig.password()).isEmpty();
        assertThat(defaultConfig.isSqlite()).isFalse();

        Path sqliteFile = tempDir.resolve("custom.db");
        StoreDatabaseConfig explicitSqlite = StoreDatabasePreparerMain.parseArgs(new String[] {
            "--store.db.dir=" + tempDir,
            "--spring.datasource.url=jdbc:sqlite:" + sqliteFile
        });
        assertThat(explicitSqlite.isSqlite()).isTrue();
        assertThat(explicitSqlite.driverClassName()).isEqualTo(StoreDatabaseConfig.SQLITE_DRIVER_CLASS_NAME);
        assertThat(explicitSqlite.hibernateDialectClassName()).isEqualTo(StoreDatabaseConfig.SQLITE_DIALECT_CLASS_NAME);
        assertThat(explicitSqlite.username()).isEmpty();

        assertThatThrownBy(() -> new StoreDatabaseConfig(tempDir, "   ", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoreDatabaseConfig(tempDir, "jdbc:unknown:mem", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
