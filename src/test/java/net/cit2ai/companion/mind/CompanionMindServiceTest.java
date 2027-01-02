package net.cit2ai.companion.mind;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionMindServiceTest {
    @TempDir
    Path tempDir;

    @Test
    void editingThePersonalityFileReseedsTraitsAndResetReturnsToTheCurrentFile() {
        DatabaseSettings settings = DatabaseSettings.sqlite("mind-service.db", "cit2ai_");
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        String shy = "You are a shy, timid, cautious companion.";
        String bold = "You are a bold, brave, daring, confident companion.";
        CompanionMindSettings mindSettings = CompanionMindSettings.defaults();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            CompanionMindStore store = new CompanionMindStore(pool);
            CompanionMindService mind = new CompanionMindService(
                    store,
                    mindSettings,
                    null,
                    null,
                    null,
                    Logger.getAnonymousLogger()
            );

            PersonalityState first = mind.ensurePersonality(companion, "companion", shy);
            double shyBoldness = TraitSet.seeded(mindSettings.seededTraits(shy), mindSettings.maxStep()).get("boldness");
            assertEquals(shyBoldness, first.traits().get("boldness"), 0.0001);
            assertTrue(first.traits().get("boldness") < 0.50);

            TraitSet drifted = first.traits().applyDeltas(Map.of("boldness", mindSettings.maxStep()));
            store.savePersonality(first.withTraits(drifted, System.currentTimeMillis()));
            PersonalityState sameFile = mind.ensurePersonality(companion, "companion", shy);
            assertEquals(drifted.get("boldness"), sameFile.traits().get("boldness"), 0.0001);

            PersonalityState edited = mind.ensurePersonality(companion, "companion", bold);
            double boldBoldness = TraitSet.seeded(mindSettings.seededTraits(bold), mindSettings.maxStep()).get("boldness");
            assertEquals(boldBoldness, edited.traits().get("boldness"), 0.0001);
            assertTrue(edited.traits().get("boldness") > sameFile.traits().get("boldness"));

            store.appendTurn(companion, player, "user", "hello", 4);
            store.saveRelationship(new RelationshipProfile(companion, player, "Travel partners", "warm", 0.7, 0.6, 11L));
            mind.resetToStarter(companion, "companion", bold);
            assertTrue(store.recentTurns(companion, player, 4).isEmpty());
            assertTrue(store.loadRelationship(companion, player).isEmpty());
            PersonalityState reset = store.loadPersonality(companion, mindSettings.seededTraits(bold), mindSettings.maxStep()).orElseThrow();
            assertEquals(boldBoldness, reset.traits().get("boldness"), 0.0001);
            assertEquals(TraitDeriver.fingerprint("companion", bold), reset.seededFrom());
            assertEquals(List.of(), store.listEpisodes(companion, player));
        }
    }

    @Test
    void forgetAndResetIgnoreInFlightTurnsFromThePreviousGeneration() {
        DatabaseSettings settings = DatabaseSettings.sqlite("mind-generation.db", "cit2ai_");
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID npc = UUID.randomUUID();
        CompanionMindSettings mindSettings = CompanionMindSettings.defaults();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            CompanionMindStore store = new CompanionMindStore(pool);
            CompanionMindService mind = new CompanionMindService(
                    store,
                    mindSettings,
                    null,
                    null,
                    null,
                    Logger.getAnonymousLogger()
            );
            long generation = mind.generation(companion, player);
            mind.recordTurn(companion, player, npc, "user", "hello", generation);
            mind.forget(companion, player);
            mind.recordTurn(companion, player, npc, "assistant", "stale reply", generation);
            assertTrue(store.recentTurns(companion, player, 4).isEmpty());

            long next = mind.generation(companion, player);
            mind.recordTurn(companion, player, npc, "user", "again", next);
            mind.resetToStarter(companion, "companion", "You are a helpful trail companion.");
            mind.recordTurn(companion, player, npc, "assistant", "also stale", next);
            assertTrue(store.recentTurns(companion, player, 4).isEmpty());
        }
    }
}
