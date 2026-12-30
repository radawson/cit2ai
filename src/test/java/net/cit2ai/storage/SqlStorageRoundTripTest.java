package net.cit2ai.storage;

import net.cit2ai.api.ActionType;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.MemoryScope;
import net.cit2ai.conversation.DelayMessageSet;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.NpcBindingStore;
import net.cit2ai.personality.Waypoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlStorageRoundTripTest {
    @TempDir
    Path tempDir;

    @Test
    void sqliteRoundTripKeepsBindingsMemoriesAndEmbeddings() {
        Path db = tempDir.resolve("memory.db");
        DatabaseSettings settings = DatabaseSettings.sqlite(db.getFileName().toString(), "cit2ai_");
        UUID npc = UUID.randomUUID();
        UUID player = UUID.randomUUID();

        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            new LegacyMigrator(pool, Logger.getLogger("test")).migrateIfNeeded(tempDir);

            NpcBindingStore bindings = new NpcBindingStore(pool);
            NpcBinding binding = new NpcBinding(
                    npc,
                    "blacksmith",
                    "Borin",
                    EnumSet.of(ActionType.WALK_TO, ActionType.EMOTE),
                    Map.of("forge", new Waypoint("forge", "world", 12.5, 64.0, -8.5)),
                    Map.of("wave", new EmoteDefinition("wave", true, "entity.villager.yes", "HEART")),
                    new DelayMessageSet(
                            List.of("<gray>{name} squints at the horizon...</gray>"),
                            List.of("{name} is still thinking..."),
                            List.of("{name} lost the thread.")
                    )
            );
            bindings.save(binding);
            bindings.reload();

            NpcBinding loaded = bindings.find(npc).orElseThrow();
            assertEquals("blacksmith", loaded.personality());
            assertEquals("Borin", loaded.displayName());
            assertTrue(loaded.allowedActions().contains(ActionType.WALK_TO));
            assertEquals("world", loaded.waypoints().get("forge").world());
            assertEquals(12.5, loaded.waypoints().get("forge").x());
            assertTrue(loaded.emotes().get("wave").swing());
            assertEquals("<gray>{name} squints at the horizon...</gray>", loaded.delayMessages().considering().getFirst());
            assertEquals("{name} is still thinking...", loaded.delayMessages().thinking().getFirst());
            assertEquals("{name} lost the thread.", loaded.delayMessages().fallback().getFirst());

            try (SqlMemoryStore memory = new SqlMemoryStore(pool)) {
                assertEquals("wal", memory.journalMode().toLowerCase());
                memory.appendTurn(npc, player, "user", "Where is the forge?");
                memory.appendTurn(npc, player, "assistant", "East of the square.");
                memory.savePlayerMemory(npc, player, "Asked about the forge", new float[]{1f, 0f, 0f});
                memory.saveWorldFact(npc, "The forge sits east of the square", new float[]{0.9f, 0.1f, 0f});
                memory.saveRelationshipNote(npc, player, "Curious about local trades");
                assertEquals("Curious about local trades", memory.relationshipNote(npc, player).orElseThrow());
                memory.saveSummaryAndPrune(npc, player, "Asked about the forge", 2);

                assertEquals(2, memory.turnCount(npc, player));
                assertEquals("Asked about the forge", memory.relationshipNote(npc, player).orElseThrow());
                assertEquals("Asked about the forge", memory.summary(npc, player).orElseThrow());

                List<MemoryRecord> hits = memory.retrieveRelevant(npc, player, new float[]{1f, 0f, 0f}, 5, 0.5);
                assertEquals(2, hits.size());
                assertTrue(hits.stream().anyMatch(record -> record.scope() == MemoryScope.PLAYER));
                assertTrue(hits.stream().anyMatch(record -> record.scope() == MemoryScope.WORLD));
            }

            bindings.delete(npc);
            bindings.reload();
            assertTrue(bindings.find(npc).isEmpty());
        }
    }
}
