package net.cit2ai.storage;

import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.Waypoint;
import net.cit2ai.personality.YamlNpcBindingReader;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public final class LegacyMigrator {
    public static final String META_KEY = "legacy_files_migrated";

    private final DatabasePool pool;
    private final Logger logger;

    public LegacyMigrator(DatabasePool pool, Logger logger) {
        this.pool = pool;
        this.logger = logger;
    }

    public MigrationReport migrateIfNeeded(Path dataFolder) {
        if (alreadyMigrated()) {
            MigrationReport skipped = MigrationReport.skipped();
            logger.info(skipped.summary());
            return skipped;
        }
        Path yamlFolder = dataFolder.resolve("npcs");
        Path legacySqlite = resolveLegacySqlite(dataFolder);
        MigrationReport report = Sql.inTransaction(pool, connection -> {
            YamlImport yaml = importYamlBindings(connection, yamlFolder);
            MemoryImport memory = importLegacyMemories(connection, legacySqlite);
            writeMeta(connection, "1");
            return new MigrationReport(
                    false,
                    yaml.bindings,
                    yaml.waypoints,
                    yaml.emotes,
                    memory.turns,
                    memory.playerMemories,
                    memory.worldFacts,
                    memory.relationshipNotes,
                    memory.summaries,
                    yaml.skipped
            );
        });
        logger.info(report.summary());
        return report;
    }

    private boolean alreadyMigrated() {
        return Sql.withConnection(pool, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT meta_value FROM " + pool.tables().meta() + " WHERE meta_key = ?"
            )) {
                statement.setString(1, META_KEY);
                try (ResultSet rs = statement.executeQuery()) {
                    return rs.next() && "1".equals(rs.getString(1));
                }
            }
        });
    }

    private Path resolveLegacySqlite(Path dataFolder) {
        Path configured = pool.settings().sqlitePath(dataFolder);
        Path defaultMemory = dataFolder.resolve("memory.db");
        if (pool.settings().type() == DatabaseType.SQLITE) {
            if (Files.isRegularFile(configured)) {
                return configured;
            }
            if (Files.isRegularFile(defaultMemory)) {
                return defaultMemory;
            }
            return configured;
        }
        if (Files.isRegularFile(defaultMemory)) {
            return defaultMemory;
        }
        Path legacyNamed = dataFolder.resolve(pool.settings().sqliteFile());
        return Files.isRegularFile(legacyNamed) ? legacyNamed : defaultMemory;
    }

    private YamlImport importYamlBindings(Connection connection, Path yamlFolder) throws SQLException {
        YamlImport counts = new YamlImport();
        if (!Files.isDirectory(yamlFolder)) {
            return counts;
        }
        File[] files = yamlFolder.toFile().listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return counts;
        }
        TableNames tables = pool.tables();
        SqlDialect dialect = pool.dialect();
        for (File file : files) {
            var loaded = YamlNpcBindingReader.loadFile(file.toPath());
            if (loaded.isEmpty()) {
                counts.skipped++;
                continue;
            }
            NpcBinding binding = loaded.get();
            if (bindingExists(connection, tables.npcBindings(), binding.npcId().toString())) {
                continue;
            }
            insertBinding(connection, dialect, tables, binding);
            counts.bindings++;
            counts.waypoints += binding.waypoints().size();
            counts.emotes += binding.emotes().size();
        }
        return counts;
    }

    private MemoryImport importLegacyMemories(Connection dest, Path sqliteFile) throws SQLException {
        MemoryImport counts = new MemoryImport();
        if (sqliteFile == null || !Files.isRegularFile(sqliteFile)) {
            return counts;
        }
        try {
            Class.forName(JdbcDrivers.sqlite());
        } catch (ClassNotFoundException ex) {
            throw new SQLException("SQLite driver missing for legacy migration", ex);
        }
        String url = "jdbc:sqlite:" + sqliteFile.toAbsolutePath() + "?journal_mode=WAL&busy_timeout=5000";
        try (Connection source = DriverManager.getConnection(url)) {
            counts.turns = copyTurns(source, dest);
            counts.playerMemories = copyPlayerMemories(source, dest);
            counts.worldFacts = copyWorldFacts(source, dest);
            counts.relationshipNotes = copyRelationshipNotes(source, dest);
            counts.summaries = copySummaries(source, dest);
        }
        return counts;
    }

    private int copyTurns(Connection source, Connection dest) throws SQLException {
        if (!tableExists(source, "conversation_turns")) {
            return 0;
        }
        String sql = pool.dialect().insertIgnoreSql(
                pool.tables().conversationTurns(),
                "id, npc_uuid, player_uuid, role, content, created_at",
                "?, ?, ?, ?, ?, ?"
        );
        int copied = 0;
        try (Statement query = source.createStatement();
             ResultSet rs = query.executeQuery(
                     "SELECT id, npc_uuid, player_uuid, role, content, created_at FROM conversation_turns"
             );
             PreparedStatement insert = dest.prepareStatement(sql)) {
            while (rs.next()) {
                insert.setLong(1, rs.getLong("id"));
                insert.setString(2, rs.getString("npc_uuid"));
                insert.setString(3, rs.getString("player_uuid"));
                insert.setString(4, rs.getString("role"));
                insert.setString(5, rs.getString("content"));
                insert.setLong(6, rs.getLong("created_at"));
                copied += insert.executeUpdate();
            }
        }
        return copied;
    }

    private int copyPlayerMemories(Connection source, Connection dest) throws SQLException {
        if (!tableExists(source, "player_memories")) {
            return 0;
        }
        String sql = pool.dialect().insertIgnoreSql(
                pool.tables().playerMemories(),
                "id, npc_uuid, player_uuid, content, embedding, created_at",
                "?, ?, ?, ?, ?, ?"
        );
        int copied = 0;
        try (Statement query = source.createStatement();
             ResultSet rs = query.executeQuery(
                     "SELECT id, npc_uuid, player_uuid, content, embedding, created_at FROM player_memories"
             );
             PreparedStatement insert = dest.prepareStatement(sql)) {
            while (rs.next()) {
                insert.setLong(1, rs.getLong("id"));
                insert.setString(2, rs.getString("npc_uuid"));
                insert.setString(3, rs.getString("player_uuid"));
                insert.setString(4, rs.getString("content"));
                insert.setBytes(5, rs.getBytes("embedding"));
                insert.setLong(6, rs.getLong("created_at"));
                copied += insert.executeUpdate();
            }
        }
        return copied;
    }

    private int copyWorldFacts(Connection source, Connection dest) throws SQLException {
        if (!tableExists(source, "world_facts")) {
            return 0;
        }
        String sql = pool.dialect().insertIgnoreSql(
                pool.tables().worldFacts(),
                "id, npc_uuid, content, embedding, created_at",
                "?, ?, ?, ?, ?"
        );
        int copied = 0;
        try (Statement query = source.createStatement();
             ResultSet rs = query.executeQuery(
                     "SELECT id, npc_uuid, content, embedding, created_at FROM world_facts"
             );
             PreparedStatement insert = dest.prepareStatement(sql)) {
            while (rs.next()) {
                insert.setLong(1, rs.getLong("id"));
                insert.setString(2, rs.getString("npc_uuid"));
                insert.setString(3, rs.getString("content"));
                insert.setBytes(4, rs.getBytes("embedding"));
                insert.setLong(5, rs.getLong("created_at"));
                copied += insert.executeUpdate();
            }
        }
        return copied;
    }

    private int copyRelationshipNotes(Connection source, Connection dest) throws SQLException {
        if (!tableExists(source, "relationship_notes")) {
            return 0;
        }
        String sql = pool.dialect().insertIgnoreSql(
                pool.tables().relationshipNotes(),
                "npc_uuid, player_uuid, note, updated_at",
                "?, ?, ?, ?"
        );
        int copied = 0;
        try (Statement query = source.createStatement();
             ResultSet rs = query.executeQuery(
                     "SELECT npc_uuid, player_uuid, note, updated_at FROM relationship_notes"
             );
             PreparedStatement insert = dest.prepareStatement(sql)) {
            while (rs.next()) {
                insert.setString(1, rs.getString("npc_uuid"));
                insert.setString(2, rs.getString("player_uuid"));
                insert.setString(3, rs.getString("note"));
                insert.setLong(4, rs.getLong("updated_at"));
                copied += insert.executeUpdate();
            }
        }
        return copied;
    }

    private int copySummaries(Connection source, Connection dest) throws SQLException {
        if (!tableExists(source, "conversation_summaries")) {
            return 0;
        }
        String sql = pool.dialect().insertIgnoreSql(
                pool.tables().conversationSummaries(),
                "npc_uuid, player_uuid, summary, updated_at",
                "?, ?, ?, ?"
        );
        int copied = 0;
        try (Statement query = source.createStatement();
             ResultSet rs = query.executeQuery(
                     "SELECT npc_uuid, player_uuid, summary, updated_at FROM conversation_summaries"
             );
             PreparedStatement insert = dest.prepareStatement(sql)) {
            while (rs.next()) {
                insert.setString(1, rs.getString("npc_uuid"));
                insert.setString(2, rs.getString("player_uuid"));
                insert.setString(3, rs.getString("summary"));
                insert.setLong(4, rs.getLong("updated_at"));
                copied += insert.executeUpdate();
            }
        }
        return copied;
    }

    private boolean tableExists(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?"
        )) {
            statement.setString(1, table);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean bindingExists(Connection connection, String table, String npcUuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM " + table + " WHERE npc_uuid = ?"
        )) {
            statement.setString(1, npcUuid);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private void insertBinding(Connection connection, SqlDialect dialect, TableNames tables, NpcBinding binding)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(dialect.upsertBindingSql(tables.npcBindings()))) {
            statement.setString(1, binding.npcId().toString());
            statement.setString(2, binding.personality());
            statement.setString(3, binding.displayName());
            statement.setString(4, joinActions(binding));
            statement.setLong(5, Instant.now().toEpochMilli());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + tables.npcWaypoints() + " (npc_uuid, name, world, x, y, z) VALUES (?, ?, ?, ?, ?, ?)"
        )) {
            for (Waypoint waypoint : binding.waypoints().values()) {
                statement.setString(1, binding.npcId().toString());
                statement.setString(2, waypoint.name());
                statement.setString(3, waypoint.world());
                statement.setDouble(4, waypoint.x());
                statement.setDouble(5, waypoint.y());
                statement.setDouble(6, waypoint.z());
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + tables.npcEmotes()
                        + " (npc_uuid, name, swing, sound, particle) VALUES (?, ?, ?, ?, ?)"
        )) {
            for (EmoteDefinition emote : binding.emotes().values()) {
                statement.setString(1, binding.npcId().toString());
                statement.setString(2, emote.name());
                statement.setBoolean(3, emote.swing());
                statement.setString(4, emote.sound() == null ? "" : emote.sound());
                statement.setString(5, emote.particle() == null ? "" : emote.particle());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private void writeMeta(Connection connection, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(pool.dialect().upsertMetaSql(pool.tables().meta()))) {
            statement.setString(1, META_KEY);
            statement.setString(2, value);
            statement.executeUpdate();
        }
    }

    public static String joinActions(NpcBinding binding) {
        if (binding.allowedActions().isEmpty()) {
            return "";
        }
        return binding.allowedActions().stream()
                .map(action -> action.wireName())
                .sorted()
                .collect(Collectors.joining(","));
    }

    private static final class YamlImport {
        int bindings;
        int waypoints;
        int emotes;
        int skipped;
    }

    private static final class MemoryImport {
        int turns;
        int playerMemories;
        int worldFacts;
        int relationshipNotes;
        int summaries;
    }
}
