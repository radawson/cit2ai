package net.cit2ai.storage;

import java.sql.Connection;
import java.sql.ResultSet;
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
                        updated_at BIGINT NOT NULL,
                        companion %s,
                        companion_uuid VARCHAR(36) NOT NULL,
                        companion_name VARCHAR(64) NOT NULL,
                        skin_kind VARCHAR(16) NOT NULL,
                        skin_name VARCHAR(64) NOT NULL,
                        skin_texture TEXT,
                        skin_signature TEXT
                    )
                    """.formatted(
                    tables.avatarState(),
                    dialect.booleanType(),
                    dialect.booleanType(),
                    dialect.booleanType()
            ));
            addAvatarStateColumns(connection, statement, dialect, tables.avatarState());
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id VARCHAR(32) NOT NULL PRIMARY KEY,
                        contents %s NOT NULL,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.avatarInventory(), dialect.blobType()));
            migrateCompanionTables(connection, statement, dialect, tables);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        companion_id VARCHAR(36) NOT NULL PRIMARY KEY,
                        owner_uuid VARCHAR(36) NOT NULL,
                        npc_uuid VARCHAR(36) NOT NULL,
                        npc_id INTEGER NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        world VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        yaw FLOAT NOT NULL,
                        pitch FLOAT NOT NULL,
                        spawned %s,
                        parked %s,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.companionState(), dialect.booleanType(), dialect.booleanType()));
            createIndex(statement, dialect, "idx_" + tables.companionState() + "_owner",
                    tables.companionState(), "owner_uuid");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        companion_id VARCHAR(36) NOT NULL PRIMARY KEY,
                        contents %s NOT NULL,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.companionInventory(), dialect.blobType()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        companion_id VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        role VARCHAR(32) NOT NULL,
                        content TEXT NOT NULL,
                        created_at BIGINT NOT NULL
                    )
                    """.formatted(tables.companionTurns(), dialect.autoIncrementPrimaryKey()));
            createIndex(statement, dialect, "idx_" + tables.companionTurns() + "_pair",
                    tables.companionTurns(), "companion_id, player_uuid, id");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        companion_id VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        content TEXT NOT NULL,
                        importance DOUBLE NOT NULL,
                        embedding %s,
                        created_at BIGINT NOT NULL,
                        last_accessed BIGINT NOT NULL
                    )
                    """.formatted(tables.companionEpisodes(), dialect.autoIncrementPrimaryKey(), dialect.blobType()));
            createIndex(statement, dialect, "idx_" + tables.companionEpisodes() + "_pair",
                    tables.companionEpisodes(), "companion_id, player_uuid");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        companion_id VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        summary TEXT NOT NULL,
                        tone VARCHAR(64) NOT NULL,
                        trust DOUBLE NOT NULL,
                        affinity DOUBLE NOT NULL,
                        updated_at BIGINT NOT NULL,
                        PRIMARY KEY (companion_id, player_uuid)
                    )
                    """.formatted(tables.companionRelationships()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        companion_id VARCHAR(36) NOT NULL PRIMARY KEY,
                        traits TEXT NOT NULL,
                        self_description TEXT NOT NULL,
                        seeded_from VARCHAR(128) NOT NULL,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(tables.companionPersonality()));
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS %s (
                        id %s,
                        companion_id VARCHAR(36) NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL,
                        kind VARCHAR(32) NOT NULL,
                        payload TEXT NOT NULL,
                        attempts INTEGER NOT NULL,
                        next_attempt_at BIGINT NOT NULL,
                        created_at BIGINT NOT NULL
                    )
                    """.formatted(tables.companionMindJobs(), dialect.autoIncrementPrimaryKey()));
            createIndex(statement, dialect, "idx_" + tables.companionMindJobs() + "_due",
                    tables.companionMindJobs(), "next_attempt_at, id");
        }
    }

    private static void migrateCompanionTables(
            Connection connection,
            Statement statement,
            SqlDialect dialect,
            TableNames tables
    ) throws SQLException {
        if (hasColumn(connection, dialect, tables.companionState(), "owner_uuid")
                && !hasColumn(connection, dialect, tables.companionState(), "companion_id")) {
            String next = tables.companionState() + "_v2";
            statement.execute("DROP TABLE IF EXISTS " + next);
            statement.execute("""
                    CREATE TABLE %s (
                        companion_id VARCHAR(36) NOT NULL PRIMARY KEY,
                        owner_uuid VARCHAR(36) NOT NULL,
                        npc_uuid VARCHAR(36) NOT NULL,
                        npc_id INTEGER NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        world VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        yaw FLOAT NOT NULL,
                        pitch FLOAT NOT NULL,
                        spawned %s,
                        parked %s,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(next, dialect.booleanType(), dialect.booleanType()));
            statement.execute("""
                    INSERT INTO %s (companion_id, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at)
                    SELECT owner_uuid, owner_uuid, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, spawned, parked, updated_at
                    FROM %s
                    """.formatted(next, tables.companionState()));
            statement.execute("DROP TABLE " + tables.companionState());
            statement.execute("ALTER TABLE " + next + " RENAME TO " + tables.companionState());
        }
        if (hasColumn(connection, dialect, tables.companionInventory(), "owner_uuid")
                && !hasColumn(connection, dialect, tables.companionInventory(), "companion_id")) {
            String next = tables.companionInventory() + "_v2";
            statement.execute("DROP TABLE IF EXISTS " + next);
            statement.execute("""
                    CREATE TABLE %s (
                        companion_id VARCHAR(36) NOT NULL PRIMARY KEY,
                        contents %s NOT NULL,
                        updated_at BIGINT NOT NULL
                    )
                    """.formatted(next, dialect.blobType()));
            statement.execute("""
                    INSERT INTO %s (companion_id, contents, updated_at)
                    SELECT owner_uuid, contents, updated_at FROM %s
                    """.formatted(next, tables.companionInventory()));
            statement.execute("DROP TABLE " + tables.companionInventory());
            statement.execute("ALTER TABLE " + next + " RENAME TO " + tables.companionInventory());
        }
    }

    private static void addAvatarStateColumns(
            Connection connection,
            Statement statement,
            SqlDialect dialect,
            String table
    ) throws SQLException {
        addColumnIfMissing(connection, statement, dialect, table, "companion", dialect.booleanType() + " DEFAULT 0");
        addColumnIfMissing(connection, statement, dialect, table, "companion_uuid", "VARCHAR(36) NOT NULL DEFAULT ''");
        addColumnIfMissing(connection, statement, dialect, table, "companion_name", "VARCHAR(64) NOT NULL DEFAULT ''");
        addColumnIfMissing(connection, statement, dialect, table, "skin_kind", "VARCHAR(16) NOT NULL DEFAULT 'none'");
        addColumnIfMissing(connection, statement, dialect, table, "skin_name", "VARCHAR(64) NOT NULL DEFAULT ''");
        addColumnIfMissing(connection, statement, dialect, table, "skin_texture", "TEXT");
        addColumnIfMissing(connection, statement, dialect, table, "skin_signature", "TEXT");
    }

    private static void addColumnIfMissing(
            Connection connection,
            Statement statement,
            SqlDialect dialect,
            String table,
            String column,
            String definition
    ) throws SQLException {
        if (hasColumn(connection, dialect, table, column)) {
            return;
        }
        statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
    }

    private static boolean hasColumn(Connection connection, SqlDialect dialect, String table, String column)
            throws SQLException {
        if (dialect == SqlDialect.SQLITE) {
            try (Statement pragma = connection.createStatement();
                 ResultSet result = pragma.executeQuery("PRAGMA table_info(" + table + ")")) {
                while (result.next()) {
                    if (column.equalsIgnoreCase(result.getString("name"))) {
                        return true;
                    }
                }
            }
            return false;
        }
        try (ResultSet result = connection.getMetaData().getColumns(connection.getCatalog(), null, table, column)) {
            if (result.next()) {
                return true;
            }
        }
        try (ResultSet result = connection.getMetaData().getColumns(
                connection.getCatalog(), null, table.toLowerCase(), column.toLowerCase())) {
            return result.next();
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
