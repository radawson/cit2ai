package net.cit2ai.companion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CompanionNamesTest {
    @Test
    void shortAndAvatarNamesAreRejected() {
        assertNotNull(CompanionNames.rejectReason("I", "Minecraft"));
        assertNotNull(CompanionNames.rejectReason("Al", "Minecraft"));
        assertNotNull(CompanionNames.rejectReason("Minecraft", "Minecraft"));
        assertNull(CompanionNames.rejectReason("Scout", "Minecraft"));
        assertEquals("Companion", CompanionNames.normalize("  ", "Companion"));
    }
}
