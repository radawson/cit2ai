package net.cit2ai.storage;

import net.cit2ai.api.ActionType;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.NpcBindingStore;
import net.cit2ai.personality.Waypoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NpcBindingReloadTest {
    @TempDir
    Path tempDir;

    @Test
    void reloadKeepsUnsavedBindingUpdatesAndDoesNotDropWaypoints() throws Exception {
        UUID npc = UUID.randomUUID();
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            NpcBindingStore store = new NpcBindingStore(pool);
            NpcBinding original = new NpcBinding(
                    npc,
                    "blacksmith",
                    "Borin",
                    EnumSet.of(ActionType.WALK_TO),
                    Map.of("forge", new Waypoint("forge", "world", 12.5, 64.0, -8.5)),
                    Map.of("wave", new EmoteDefinition("wave", true, "entity.villager.yes", "HEART"))
            );
            store.save(original);

            NpcBinding updated = new NpcBinding(
                    npc,
                    "guard",
                    "Borin",
                    original.allowedActions(),
                    original.waypoints(),
                    original.emotes()
            );
            store.remember(updated);

            CountDownLatch started = new CountDownLatch(1);
            AtomicReference<NpcBinding> seenDuringReload = new AtomicReference<>();
            Thread reader = new Thread(() -> {
                started.countDown();
                seenDuringReload.set(store.find(npc).orElse(null));
            });
            reader.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            store.reload();
            reader.join(2000);

            NpcBinding loaded = store.find(npc).orElseThrow();
            assertEquals("guard", loaded.personality());
            assertEquals(12.5, loaded.waypoints().get("forge").x());
            assertTrue(loaded.emotes().containsKey("wave"));
            if (seenDuringReload.get() != null) {
                assertEquals(12.5, seenDuringReload.get().waypoints().get("forge").x());
            }
        }
    }
}
