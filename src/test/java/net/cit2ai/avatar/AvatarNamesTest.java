package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AvatarNamesTest {
    @Test
    void spawnUsesRequestedNameThenExistingThenConfig() {
        assertEquals("Minecraft", AvatarNames.resolveSpawnName("Minecraft", "Guide", "Guide"));
        assertEquals("Minecraft", AvatarNames.resolveSpawnName("  ", "Minecraft", "Guide"));
        assertEquals("Guide", AvatarNames.resolveSpawnName(null, null, "Guide"));
    }

    @Test
    void sayLabelsPreferSpawnedAndPersistedNames() {
        assertEquals("Minecraft", AvatarNames.displayName("Minecraft", "Guide", "Guide", "Guide"));
        assertEquals("Minecraft", AvatarNames.displayName(null, "Minecraft", "Guide", "Guide"));
        assertEquals("Minecraft", AvatarNames.displayName(null, null, "Minecraft", "Guide"));
        assertEquals("Guide", AvatarNames.displayName(null, null, null, "Guide"));
    }

    @Test
    void commandReadsNameWithOrWithoutWorld() {
        assertEquals("Minecraft", AvatarNames.requestedCommandName(
                new String[]{"avatar", "spawn", "0", "80", "0", "Minecraft"}));
        assertEquals("Minecraft", AvatarNames.requestedCommandName(
                new String[]{"avatar", "spawn", "world", "0", "80", "0", "Minecraft"}));
        assertEquals("Minecraft", AvatarNames.requestedCommandName(
                new String[]{"avatar", "spawn", "Minecraft"}));
        assertEquals("123", AvatarNames.requestedCommandName(
                new String[]{"avatar", "spawn", "123"}));
        assertNull(AvatarNames.requestedCommandName(new String[]{"avatar", "spawn", "0", "80", "0"}));
        assertNull(AvatarNames.requestedCommandName(new String[]{"avatar", "spawn", "world", "0", "80", "0"}));
    }
}
