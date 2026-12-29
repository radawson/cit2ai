package net.cit2ai.storage;

import net.cit2ai.memory.EmbeddingCodec;
import net.cit2ai.personality.NpcBindingStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyMigrationTest {
    @TempDir
    Path tempDir;

    @Test
    void migratesYamlBindingsAndLegacySqliteThenLeavesOriginals() throws Exception {
        UUID npc = UUID.fromString("2b0c0d3e-1111-2222-3333-444444444444");
        UUID player = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        Path yamlFolder = tempDir.resolve("npcs");
        Files.createDirectories(yamlFolder);
        Path yaml = yamlFolder.resolve(npc + ".yml");
        Files.writeString(yaml, """
                npc-uuid: "%s"
                personality: blacksmith
                display-name: Borin
                allowed-actions:
                  - walk_to
                  - emote
                waypoints:
                  forge:
                    world: world
                    x: 12.5
                    y: 64.0
                    z: -8.5
                emotes:
                  wave:
                    swing: true
                    sound: entity.villager.yes
                    particle: HEART
                """.formatted(npc), StandardCharsets.UTF_8);

        Path personalities = tempDir.resolve("personalities");
        Files.createDirectories(personalities);
        Path personality = personalities.resolve("guard.md");
        Files.writeString(personality, "You are a town guard.", StandardCharsets.UTF_8);

        Path legacyDb = tempDir.resolve("memory.db");
        writeLegacySqlite(legacyDb, npc, player);

        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            LegacyMigrator migrator = new LegacyMigrator(pool, Logger.getLogger("test"));
            MigrationReport first = migrator.migrateIfNeeded(tempDir);
            assertFalse(first.alreadyMigrated());
            assertEquals(1, first.bindings());
            assertEquals(1, first.waypoints());
            assertEquals(1, first.emotes());
            assertEquals(2, first.conversationTurns());
            assertEquals(1, first.playerMemories());
            assertEquals(1, first.worldFacts());
            assertEquals(1, first.relationshipNotes());
            assertEquals(1, first.conversationSummaries());

            NpcBindingStore bindings = new NpcBindingStore(pool);
            bindings.reload();
            assertEquals("blacksmith", bindings.find(npc).orElseThrow().personality());
            assertEquals("Borin", bindings.find(npc).orElseThrow().displayName());
            assertEquals(12.5, bindings.find(npc).orElseThrow().waypoints().get("forge").x());

            try (SqlMemoryStore memory = new SqlMemoryStore(pool)) {
                assertEquals(2, memory.turnCount(npc, player));
                assertEquals("Asked about the forge", memory.listPlayerMemories(npc, player).getFirst().content());
                assertEquals(1f, memory.listPlayerMemories(npc, player).getFirst().embedding()[0]);
                assertEquals("The forge sits east of the square", memory.listWorldFacts(npc).getFirst().content());
                assertEquals("Curious about local trades", memory.relationshipNote(npc, player).orElseThrow());
                assertEquals("Talked about the forge", memory.summary(npc, player).orElseThrow());
            }

            MigrationReport second = migrator.migrateIfNeeded(tempDir);
            assertTrue(second.alreadyMigrated());
            try (SqlMemoryStore memory = new SqlMemoryStore(pool)) {
                assertEquals(2, memory.turnCount(npc, player));
            }
        }

        assertTrue(Files.exists(yaml));
        assertTrue(Files.exists(legacyDb));
        assertTrue(Files.exists(personality));
        assertEquals("You are a town guard.", Files.readString(personality, StandardCharsets.UTF_8));
    }

    @Test
    void mysqlImportPrefersConfiguredSqliteFileOverDefaultMemoryDb() throws Exception {
        Path custom = tempDir.resolve("citizens-memory.db");
        Path unusedDefault = tempDir.resolve("memory.db");
        Files.writeString(custom, "custom", StandardCharsets.UTF_8);
        Files.writeString(unusedDefault, "default", StandardCharsets.UTF_8);
        DatabaseSettings mysql = new DatabaseSettings(
                DatabaseType.MYSQL,
                "cit2ai_",
                "citizens-memory.db",
                "10.10.13.212",
                3306,
                "minecraft",
                "cit2ai",
                "",
                10,
                1,
                10000L,
                600000L,
                1800000L
        );
        assertEquals(custom, LegacyMigrator.resolveLegacySqlite(mysql, tempDir));
    }

    private static void writeLegacySqlite(Path db, UUID npc, UUID player) throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE conversation_turns (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE player_memories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        content TEXT NOT NULL,
                        embedding BLOB,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE world_facts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        npc_uuid TEXT NOT NULL,
                        content TEXT NOT NULL,
                        embedding BLOB,
                        created_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE relationship_notes (
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        note TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE conversation_summaries (
                        npc_uuid TEXT NOT NULL,
                        player_uuid TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (npc_uuid, player_uuid)
                    )
                    """);
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO conversation_turns (npc_uuid, player_uuid, role, content, created_at) VALUES (?, ?, ?, ?, ?)"
            )) {
                insert.setString(1, npc.toString());
                insert.setString(2, player.toString());
                insert.setString(3, "user");
                insert.setString(4, "Where is the forge?");
                insert.setLong(5, 1L);
                insert.executeUpdate();
                insert.setString(3, "assistant");
                insert.setString(4, "East of the square.");
                insert.setLong(5, 2L);
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO player_memories (npc_uuid, player_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?, ?)"
            )) {
                insert.setString(1, npc.toString());
                insert.setString(2, player.toString());
                insert.setString(3, "Asked about the forge");
                insert.setBytes(4, EmbeddingCodec.encode(new float[]{1f, 0f, 0f}));
                insert.setLong(5, 3L);
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO world_facts (npc_uuid, content, embedding, created_at) VALUES (?, ?, ?, ?)"
            )) {
                insert.setString(1, npc.toString());
                insert.setString(2, "The forge sits east of the square");
                insert.setBytes(3, EmbeddingCodec.encode(new float[]{0.9f, 0.1f, 0f}));
                insert.setLong(4, 4L);
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO relationship_notes (npc_uuid, player_uuid, note, updated_at) VALUES (?, ?, ?, ?)"
            )) {
                insert.setString(1, npc.toString());
                insert.setString(2, player.toString());
                insert.setString(3, "Curious about local trades");
                insert.setLong(4, 5L);
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO conversation_summaries (npc_uuid, player_uuid, summary, updated_at) VALUES (?, ?, ?, ?)"
            )) {
                insert.setString(1, npc.toString());
                insert.setString(2, player.toString());
                insert.setString(3, "Talked about the forge");
                insert.setLong(4, 6L);
                insert.executeUpdate();
            }
        }
    }
}
