package net.cit2ai.companion;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompanionMemoryTest {
    @Test
    void keepsOnlyTheConfiguredRecentTurns() {
        CompanionMemory memory = new CompanionMemory(4);
        UUID npc = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        memory.append(npc, player, "user", "one");
        memory.append(npc, player, "assistant", "two");
        memory.append(npc, player, "user", "three");
        memory.append(npc, player, "assistant", "four");
        memory.append(npc, player, "user", "five");
        assertEquals(4, memory.size());
        assertEquals("two", memory.recent().getFirst().content());
        assertEquals("five", memory.recent().getLast().content());
    }
}
