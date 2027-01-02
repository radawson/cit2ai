package net.cit2ai.companion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionChatTest {
    @Test
    void addressedChatMatchesCompanionNameButNotAvatarAsk() {
        assertTrue(CompanionChat.addressed("Companion, wait here", "Companion"));
        assertTrue(CompanionChat.addressed("@Companion look north", "Companion"));
        assertFalse(CompanionChat.addressed("/ask hello", "Companion"));
        assertFalse(CompanionChat.addressed("hello there", "Companion"));
        assertFalse(CompanionChat.addressed("I think so", "I"));
    }

    @Test
    void ownerHearsAnywhereAndNearbyPlayersUseRadius() {
        assertTrue(CompanionChat.canHear(true, false, false, 500.0, 32.0));
        assertTrue(CompanionChat.canHear(false, true, true, 16.0, 32.0));
        assertFalse(CompanionChat.canHear(false, true, true, 40.0, 32.0));
        assertFalse(CompanionChat.canHear(false, false, true, 4.0, 32.0));
    }
}
