package net.cit2ai.storage;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class SchemaInstaller {
    private SchemaInstaller() {
    }

    public static void install(DatabasePool pool) {
        Sql.inTransaction(pool, connection -> {
            createTables(connection, pool.dialect(), pool.tables());
            return null;
        });
    }

    static void createTables(Connection connection, SqlDialect dialect, TableNames tables) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        meta_key VARCHAR(64) NOT NULL PRIMARY KEY,
                        meta_value TEXT NOT NULL
                    )
                    """.formatted(tables.meta()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                        personality VARCHAR(128) NOT NULL,
                        display_name VARCHAR(128) NOT NULL,
                        allowed_actions TEXT,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.npcBindings()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        world VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        PRIMARY KEY (npc_uuid, name)
                    )
                    """.formatted(tables.npcWaypoints()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        swing %s,
                        sound VARCHAR(128) NOT NULL,
                        particle VARCHAR(64) NOT NULL,
                        PRIMARY KEY (npc_uuid, name)
                    )
                    """.formatted(tables.npcEmotes(), dialect.booleanType()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL,
                        kind VARCHAR(32) NOT NULL,
                        sort_order INTEGER NOT NULL,
                        message TEXT NOT NULL,
                        PRIMARY KEY (npc_uuid, kind, sort_order)
                    )
                    """.formatted(tables.npcDelayMessages()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        npc_uuid VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        role VARCHAR(32) NOT NULL,
                        content TEXT NOT NULL,
                        created_at BIGINT NOT NULL
                    )
                    """.formatted(tables.conversationTurns(), dialect.autoIncrementPrimaryKey()));
            createIndex(statement, dialect, "idx_" + tables.conversationTurns() + "_pair",
                    tables.conversationTurns(), "npc_uuid, player_uuid, id");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        npc_uuid VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        content TEXT NOT NULL,
                        embedding %s,
                        created_at BIGINT NOT NULL
                    )
                    """.formatted(tables.playerMemories(), dialect.autoIncrementPrimaryKey(), dialect.blobType()));
            createIndex(statement, dialect, "idx_" + tables.playerMemories() + "_pair",
                    tables.playerMemories(), "npc_uuid, player_uuid");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        npc_uuid VARCHAR(36) NOT NULL,
                        content TEXT NOT NULL,
                        embedding %s,
                        created_at BIGINT NOT NULL
                    )
                    """.formatted(tables.worldFacts(), dialect.autoIncrementPrimaryKey(), dialect.blobType()));
            createIndex(statement, dialect, "idx_" + tables.worldFacts() + "_npc",
                    tables.worldFacts(), "npc_uuid");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        note TEXT NOT NULL,
                        updated_at BIGINT NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """.formatted(tables.relationshipNotes()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        npc_uuid VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        summary TEXT NOT NULL,
                        updated_at BIGINT NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """.formatted(tables.conversationSummaries()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id VARCHAR(32) NOT NULL PRIMARY KEY,
                        npc_uuid VARCHAR(36) NOT NULL,
                        npc_id INTEGER NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        world VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        yaw FLOAT NOT NULL,
                        pitch FLOAT NOT NULL,
                        flying %s,
                        spawned %s,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.avatarState(), dialect.booleanType(), dialect.booleanType()));
        }
    }

    private static void createIndex(
            Statement statement,
            SqlDialect dialect,
            String indexName,
            String table,
            String columns
    ) throws SQLException {
        String sql = dialect == SqlDialect.MYSQL
                ? "CREATE INDEX " + indexName + " ON " + table + " (" + columns + ")"
                : "CREATE INDEX IF NOT EXISTS " + indexName + " ON " + table + " (" + columns + ")";
        try {
            statement.execute(sql);
        } catch (SQLException ex) {
            if (dialect != SqlDialect.MYSQL || !duplicateIndex(ex)) {
                throw ex;
            }
        }
    }

    private static boolean duplicateIndex(SQLException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
        return ex.getErrorCode() == 1061 || message.contains("duplicate key name");
    }
}
