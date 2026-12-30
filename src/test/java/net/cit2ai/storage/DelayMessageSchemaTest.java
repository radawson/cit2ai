package net.cit2ai.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DelayMessageSchemaTest {
    @TempDir
    Path tempDir;

    @Test
    void installerAddsPrefixedDelayMessageTableToExistingDatabase() throws Exception {
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            SchemaInstaller.install(pool);
            try (Connection connection = pool.connection();
                 Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT name FROM sqlite_master WHERE type='table' AND name='cit2ai_npc_delay_messages'"
                 )) {
                assertTrue(rs.next());
            }
        }
    }
}
