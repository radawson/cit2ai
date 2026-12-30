package net.cit2ai.avatar;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarStateStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void sqliteRoundTripKeepsAvatarPose() {
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        UUID npc = UUID.randomUUID();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            AvatarStateStore store = new AvatarStateStore(pool);
            store.save(new AvatarState(npc, 7, "Guide", "world", 12.5, 65.0, -3.25, 90f, -10f, true, true, 1234L));
            AvatarState loaded = store.load().orElseThrow();
            assertEquals(npc, loaded.npcId());
            assertEquals("Guide", loaded.name());
            assertEquals("world", loaded.world());
            assertEquals(12.5, loaded.x());
            assertEquals(90f, loaded.yaw());
            assertTrue(loaded.flying());
            assertTrue(loaded.spawned());
        }
    }
}
