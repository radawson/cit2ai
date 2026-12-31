package net.cit2ai.avatar;

import net.cit2ai.storage.DatabasePool;
import net.cit2ai.storage.DatabaseSettings;
import net.cit2ai.storage.SchemaInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarStateStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void sqliteRoundTripKeepsAvatarPoseCompanionAndSkin() {
        DatabaseSettings settings = DatabaseSettings.sqlite("memory.db", "cit2ai_");
        UUID npc = UUID.randomUUID();
        UUID companion = UUID.randomUUID();
        try (DatabasePool pool = DatabasePool.open(settings, tempDir)) {
            SchemaInstaller.install(pool);
            AvatarStateStore store = new AvatarStateStore(pool);
            store.save(new AvatarState(
                    npc, 7, "Minecraft", "world", 12.5, 65.0, -3.25, 90f, -10f, true, true, 1234L,
                    true, companion, "Rick", AvatarSkin.player("HammerHedd", "tex-value", "tex-sig")
            ));
            AvatarState loaded = store.load().orElseThrow();
            assertEquals(npc, loaded.npcId());
            assertEquals("Minecraft", loaded.name());
            assertEquals("world", loaded.world());
            assertEquals(12.5, loaded.x());
            assertEquals(90f, loaded.yaw());
            assertTrue(loaded.flying());
            assertTrue(loaded.spawned());
            assertTrue(loaded.companion());
            assertEquals(companion, loaded.companionId());
            assertEquals("Rick", loaded.companionName());
            assertEquals("HammerHedd", loaded.skin().playerName());
            assertEquals("tex-value", loaded.skin().texture());
            assertEquals("tex-sig", loaded.skin().signature());
        }
    }

    @Test
    void installerAddsCompanionAndSkinColumnsToExistingAvatarTable() throws Exception {
        DatabaseSettings settings = DatabaseSettings.sqlite("legacy.db", "cit2ai_");
        try (DatabasePool pool = DatabasePool.open(settings, tempDir);
             Connection connection = pool.connection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE cit2ai_avatar_state (
                        id VARCHAR(32) NOT NULL PRIMARY KEY,
                        npc_uuid VARCHAR(36) NOT NULL,
                        npc_id INTEGER NOT NULL,
                        name VARCHAR(64) NOT NULL,
                        world VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        yaw FLOAT NOT NULL,
                        pitch FLOAT NOT NULL,
                        flying INTEGER NOT NULL,
                        spawned INTEGER NOT NULL,
                        updated_at BIGINT NOT NULL
                    )
                    """);
            statement.execute("""
                    INSERT INTO cit2ai_avatar_state
                    (id, npc_uuid, npc_id, name, world, x, y, z, yaw, pitch, flying, spawned, updated_at)
                    VALUES ('default', '00000000-0000-0000-0000-000000000001', 1, 'Guide', 'world',
                            1, 2, 3, 4, 5, 0, 1, 9)
                    """);
            SchemaInstaller.install(pool);
            AvatarState loaded = new AvatarStateStore(pool).load().orElseThrow();
            assertEquals("Guide", loaded.name());
            assertTrue(loaded.spawned());
            assertEquals(AvatarSkin.Kind.DEFAULT, loaded.skin().kind());
        }
    }
}
