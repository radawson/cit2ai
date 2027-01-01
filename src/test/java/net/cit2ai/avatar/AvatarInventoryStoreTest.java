package net.cit2ai.avatar;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarInventoryStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void codecRoundTripKeepsSlotPayloads() {
        byte[] named = "custom-name-and-pdc".getBytes(StandardCharsets.UTF_8);
        byte[] helmet = "enchanted-helmet".getBytes(StandardCharsets.UTF_8);
        AvatarInventoryCodec.Snapshot snapshot = new AvatarInventoryCodec.Snapshot(
                List.of(new AvatarInventoryCodec.StoredItem(4, "", named)),
                Map.of(AvatarEquipSlots.HEAD, helmet)
        );
        AvatarInventoryCodec.Snapshot decoded = AvatarInventoryCodec.decode(AvatarInventoryCodec.encode(snapshot));
        assertEquals(1, decoded.storage().size());
        assertEquals(4, decoded.storage().getFirst().slot());
        assertArrayEquals(named, decoded.storage().getFirst().payload());
        assertArrayEquals(helmet, decoded.equipment().get(AvatarEquipSlots.HEAD));
    }

    @Test
    void sqliteRoundTripKeepsInventoryBlobAndPrefix() {
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        byte[] coin = "cotr-coin-pdc".getBytes(StandardCharsets.UTF_8);
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            assertEquals("cit2ai_avatar_inventory", pool.tables().avatarInventory());
            AvatarInventoryStore store = new AvatarInventoryStore(pool);
            store.save(new AvatarInventoryCodec.Snapshot(
                    List.of(new AvatarInventoryCodec.StoredItem(0, "", coin)),
                    Map.of()
            ));
            AvatarInventoryCodec.Snapshot loaded = store.load().orElseThrow();
            assertArrayEquals(coin, loaded.storage().getFirst().payload());
            store.save(AvatarInventoryCodec.Snapshot.empty());
            assertTrue(store.load().orElseThrow().isEmpty());
        }
    }
}
