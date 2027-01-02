package net.cit2ai.companion.mind;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelationshipProfileTest {
    @Test
    void trustOnlyUpdatesStillAppearInPromptText() {
        RelationshipProfile profile = new RelationshipProfile(
                UUID.randomUUID(), UUID.randomUUID(), "", "", 0.8, 0.7, 20L
        );
        assertFalse(profile.blank());
        assertTrue(profile.promptText().contains("Trust 0.80"));
        assertTrue(profile.promptText().contains("affinity 0.70"));
    }
}
