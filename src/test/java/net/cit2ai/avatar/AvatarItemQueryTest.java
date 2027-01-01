package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarItemQueryTest {
    @Test
    void exactNamesBeatPartialTokensAndRejectLongerWords() {
        assertEquals(AvatarItemQuery.EXACT, AvatarItemQuery.rank("STONE", "stone", "stone"));
        assertEquals(AvatarItemQuery.TOKENS, AvatarItemQuery.rank("STONE_SWORD", "stone sword", "stone"));
        assertEquals(AvatarItemQuery.NONE, AvatarItemQuery.rank("COBBLESTONE", "cobblestone", "stone"));
        assertEquals(AvatarItemQuery.EXACT, AvatarItemQuery.rank("DIAMOND_SWORD", "diamond sword", "diamond sword"));
        assertEquals(AvatarItemQuery.TOKENS, AvatarItemQuery.rank("DIAMOND_SWORD", "diamond sword", "sword"));
        assertTrue(AvatarItemQuery.rank("BREAD", "bread", "stone") < AvatarItemQuery.TOKENS);
    }
}
