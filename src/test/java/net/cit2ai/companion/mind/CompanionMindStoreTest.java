package net.cit2ai.companion.mind;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionMindStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void sqliteRoundTripKeepsTurnsMemoriesTraitsAndJobs() {
        DatabaseSettings settings = DatabaseSettings.sqlite("mind.db", "cit2ai_");
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            assertEquals("cit2ai_companion_turns", pool.tables().companionTurns());
            CompanionMindStore store = new CompanionMindStore(pool);
            store.appendTurn(companion, player, "user", "hello", 4);
            store.appendTurn(companion, player, "assistant", "hi", 4);
            store.appendTurn(companion, player, "user", "again", 4);
            List<ChatTurn> turns = store.recentTurns(companion, player, 2);
            assertEquals(2, turns.size());
            assertEquals("hi", turns.getFirst().content());

            float[] embedding = new float[] {0.1f, 0.2f, 0.3f};
            long id = store.insertEpisode(new Episode(0L, companion, player, "likes bread", 7, embedding, 10L, 10L, 0.0));
            Episode loaded = store.listEpisodes(companion, player).getFirst();
            assertEquals(id, loaded.id());
            assertArrayEquals(embedding, loaded.embedding(), 0.0001f);

            store.saveRelationship(new RelationshipProfile(companion, player, "Travel partners", "warm", 0.7, 0.6, 11L));
            assertEquals("Travel partners", store.loadRelationship(companion, player).orElseThrow().summary());

            TraitSet traits = TraitSet.seeded(CompanionMindSettings.defaultTraits(0.05, 0.95), 0.04);
            store.savePersonality(new PersonalityState(companion, traits, traits.selfDescription(), "companion:1", 12L));
            PersonalityState personality = store.loadPersonality(companion, traits.specs(), 0.04).orElseThrow();
            assertEquals(traits.get("warmth"), personality.traits().get("warmth"), 0.0001);

            long jobId = store.enqueue(new MindJob(0L, companion, player, MindJob.EXTRACT, "{}", 0, 1L, 1L));
            assertEquals(1, store.dueJobs(2L, 4).size());
            store.deleteJob(jobId);
            assertTrue(store.dueJobs(2L, 4).isEmpty());

            store.forgetPair(companion, player);
            assertTrue(store.recentTurns(companion, player, 4).isEmpty());
            store.forgetCompanion(companion);
            assertTrue(store.loadPersonality(companion, traits.specs(), 0.04).isEmpty());
        }
    }
}
