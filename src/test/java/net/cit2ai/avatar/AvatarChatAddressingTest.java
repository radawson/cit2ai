package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarChatAddressingTest {
    @Test
    void addressedChatMatchesNameMentionAndAskRegardlessOfCase() {
        assertTrue(AvatarChatAddressing.addressedToAvatar("Minecraft, what is that statue?", "Minecraft"));
        assertTrue(AvatarChatAddressing.addressedToAvatar("minecraft, hello", "Minecraft"));
        assertTrue(AvatarChatAddressing.addressedToAvatar("@Minecraft look north", "Minecraft"));
        assertTrue(AvatarChatAddressing.addressedToAvatar("hey @minecraft", "Minecraft"));
        assertTrue(AvatarChatAddressing.addressedToAvatar("/ask where is the market", "Minecraft"));
        assertFalse(AvatarChatAddressing.addressedToAvatar("hello blacksmith", "Minecraft"));
        assertFalse(AvatarChatAddressing.addressedToAvatar("/say Minecraft hello", "Minecraft"));
        assertEquals("what is that statue?", AvatarChatAddressing.stripAddress("Minecraft, what is that statue?", "Minecraft"));
        assertEquals("where is the market", AvatarChatAddressing.stripAddress("/ask where is the market", "Minecraft"));
    }

    @Test
    void hearingRangeAllowsCompanionAnywhereAndOthersNearby() {
        assertTrue(AvatarChatAddressing.inHearingRange(true, false, 500.0, 32.0));
        assertTrue(AvatarChatAddressing.inHearingRange(false, true, 16.0, 32.0));
        assertFalse(AvatarChatAddressing.inHearingRange(false, true, 40.0, 32.0));
        assertFalse(AvatarChatAddressing.inHearingRange(false, false, 1.0, 32.0));
    }

    @Test
    void addressingWorksWithoutCompanionMode() {
        assertTrue(AvatarChatAddressing.addressedToAvatar("Guide, come here", "Guide"));
        assertTrue(AvatarChatAddressing.inHearingRange(false, true, 8.0, 32.0));
    }
}
