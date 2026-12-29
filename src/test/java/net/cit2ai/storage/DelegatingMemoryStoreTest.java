package net.cit2ai.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelegatingMemoryStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void rejectsCallsUntilAttachedAndStopsAfterDetach() {
        DelegatingMemoryStore proxy = new DelegatingMemoryStore();
        UUID npc = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> proxy.turnCount(npc, player));

        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            SqlMemoryStore store = new SqlMemoryStore(pool);
            proxy.attach(store);
            assertTrue(proxy.attached());
            store.appendTurn(npc, player, "user", "Hello");
            assertEquals(1, proxy.turnCount(npc, player));
            proxy.detach();
            assertFalse(proxy.attached());
            assertThrows(IllegalStateException.class, () -> proxy.turnCount(npc, player));
        }
    }
}
