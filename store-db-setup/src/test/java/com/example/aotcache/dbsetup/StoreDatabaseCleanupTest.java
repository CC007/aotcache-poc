package com.example.aotcache.dbsetup;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.sqliteJdbcUrl;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreDatabaseCleanupTest {
    @TempDir Path temp;

    @Test
    void deletesOnlyExactH2Files() throws Exception {
        var db = Files.createDirectory(temp.resolve("dedicated"));
        var stale = Files.writeString(db.resolve("retail.mv.db"), "stale");
        var trace = Files.writeString(db.resolve("retail.trace.db"), "stale");
        var other = Files.writeString(db.resolve("other.mv.db"), "keep");
        var nested = Files.createDirectories(db.resolve("nested"));
        var marker = Files.writeString(nested.resolve("retail.mv.db"), "keep");
        StoreDatabaseCleanup.clean(db.toString(), h2JdbcUrl(db));
        assertThat(stale).doesNotExist();
        assertThat(trace).doesNotExist();
        assertThat(Files.readString(other)).isEqualTo("keep");
        assertThat(Files.readString(marker)).isEqualTo("keep");
    }

    @Test
    void deletesSqliteDatabaseAndSidecarsOnly() throws Exception {
        var db = Files.createDirectory(temp.resolve("dedicated"));
        var sqlite = Files.writeString(db.resolve("retail.sqlite"), "stale");
        var wal = Files.writeString(db.resolve("retail.sqlite-wal"), "stale");
        var other = Files.writeString(db.resolve("other.sqlite"), "keep");
        StoreDatabaseCleanup.clean(db.toString(), sqliteJdbcUrl(sqlite));
        assertThat(sqlite).doesNotExist();
        assertThat(wal).doesNotExist();
        assertThat(other).exists();
    }

    @Test
    void rejectsUnsafeDirectoriesAndTraversal() {
        var root = temp.getRoot();
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean("", "jdbc:h2:mem:test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(root.toString(), "jdbc:h2:mem:test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(".", "jdbc:h2:mem:test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(temp.resolve("child/..").toString(), "jdbc:h2:mem:test"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDatabaseOutsideDedicatedDirectory() throws Exception {
        var db = Files.createDirectory(temp.resolve("dedicated"));
        var outside = Files.writeString(temp.resolve("retail.mv.db"), "keep");
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(db.toString(), h2JdbcUrl(temp)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.readString(outside)).isEqualTo("keep");
    }

    @Test
    void rejectsSymlinkedDirectoryAndCandidate() throws Exception {
        var db = Files.createDirectory(temp.resolve("dedicated"));
        var target = Files.writeString(temp.resolve("target"), "keep");
        Files.createSymbolicLink(db.resolve("retail.mv.db"), target);
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(db.toString(), h2JdbcUrl(db)))
                .isInstanceOf(IllegalArgumentException.class);
        var link = Files.createSymbolicLink(temp.resolve("link"), db);
        assertThatThrownBy(() -> StoreDatabaseCleanup.clean(link.toString(), h2JdbcUrl(link)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.readString(target)).isEqualTo("keep");
    }
}
