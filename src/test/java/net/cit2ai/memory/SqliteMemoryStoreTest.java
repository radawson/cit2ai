package net.cit2ai.memory;

import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.MemoryScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteMemoryStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void storesTurnsAndKeepsPlayerMemoriesSeparateFromWorldFacts() {
        Path db = tempDir.resolve("memory.db");
        UUID npc = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        try (SqliteMemoryStore store = new SqliteMemoryStore(db)) {
            assertEquals("wal", store.journalMode().toLowerCase());
            store.appendTurn(npc, player, "user", "Where is the forge?");
            store.appendTurn(npc, player, "assistant", "East of the square.");
            store.savePlayerMemory(npc, player, "Asked about the forge", new float[]{1f, 0f, 0f});
            store.savePlayerMemory(npc, other, "Likes quiet corners", new float[]{0f, 1f, 0f});
            store.saveWorldFact(npc, "The forge sits east of the square", new float[]{0.9f, 0.1f, 0f});
            store.saveRelationshipNote(npc, player, "Curious about local trades");

            assertEquals(2, store.turnCount(npc, player));
            assertEquals(1, store.listPlayerMemories(npc, player).size());
            assertEquals(1, store.listWorldFacts(npc).size());
            assertEquals("Curious about local trades", store.relationshipNote(npc, player).orElseThrow());

            List<MemoryRecord> hits = store.retrieveRelevant(npc, player, new float[]{1f, 0f, 0f}, 5, 0.5);
            assertEquals(2, hits.size());
            assertTrue(hits.stream().anyMatch(record -> record.scope() == MemoryScope.PLAYER));
            assertTrue(hits.stream().anyMatch(record -> record.scope() == MemoryScope.WORLD));
            assertTrue(hits.stream().noneMatch(record -> "Likes quiet corners".equals(record.content())));

            store.clearPlayer(player);
            assertEquals(0, store.turnCount(npc, player));
            assertTrue(store.listPlayerMemories(npc, player).isEmpty());
            assertEquals(1, store.listWorldFacts(npc).size());
        }
    }

    @Test
    void cosineRetrievalRanksCloserVectorsHigher() {
        assertTrue(CosineSimilarity.score(new float[]{1f, 0f}, new float[]{0.9f, 0.1f})
                > CosineSimilarity.score(new float[]{1f, 0f}, new float[]{0f, 1f}));
    }
}
