package net.cit2ai.companion;

import net.cit2ai.avatar.AvatarInventoryCodec;
import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void sqliteRoundTripHonorsPrefixAndKeepsInventory() {
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        UUID owner = UUID.randomUUID();
        UUID companionId = UUID.randomUUID();
        UUID npc = UUID.randomUUID();
        byte[] bread = "bread-pdc".getBytes(StandardCharsets.UTF_8);
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            assertEquals("cit2ai_companion_state", pool.tables().companionState());
            assertEquals("cit2ai_companion_inventory", pool.tables().companionInventory());
            CompanionStore store = new CompanionStore(pool);
            store.save(new CompanionRecord(
                    companionId, owner, npc, 12, "Scout", "world", 1.5, 64.0, -2.5, 90f, 0f, true, false, 99L
            ));
            CompanionRecord loaded = store.load(companionId).orElseThrow();
            assertEquals(npc, loaded.npcId());
            assertEquals("Scout", loaded.name());
            assertEquals(12, loaded.npcNumericId());
            assertTrue(loaded.spawned());
            CompanionInventoryStore inventory = new CompanionInventoryStore(pool, companionId);
            inventory.save(new AvatarInventoryCodec.Snapshot(
                    List.of(new AvatarInventoryCodec.StoredItem(1, "", bread)),
                    Map.of()
            ));
            assertArrayEquals(bread, inventory.load().orElseThrow().storage().getFirst().payload());
            store.delete(companionId);
            inventory.delete();
            assertTrue(store.load(companionId).isEmpty());
            assertTrue(inventory.load().isEmpty());
        }
    }

    @Test
    void oneOwnerCanKeepMoreThanOneCompanion() {
        DatabaseSettings settings = DatabaseSettings.sqlite("many.db", "cit2ai_");
        UUID owner = UUID.randomUUID();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            CompanionStore store = new CompanionStore(pool);
            store.save(new CompanionRecord(
                    UUID.randomUUID(), owner, UUID.randomUUID(), 1, "Scout", "world", 0, 64, 0, 0f, 0f, true, false, 1L
            ));
            store.save(new CompanionRecord(
                    UUID.randomUUID(), owner, UUID.randomUUID(), 2, "Wren", "world", 1, 64, 1, 0f, 0f, true, false, 2L
            ));
            assertEquals(2, store.loadByOwner(owner).size());
            store.deleteByOwner(owner);
            assertTrue(store.loadByOwner(owner).isEmpty());
        }
    }
}
