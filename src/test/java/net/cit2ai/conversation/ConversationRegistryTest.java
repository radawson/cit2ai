package net.cit2ai.conversation;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversationRegistryTest {
    @Test
    void startsTouchesTimesOutAndBlocksSecondSpeaker() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-28T00:00:00Z"));
        ConversationRegistry registry = new ConversationRegistry(clock, Duration.ofSeconds(30));
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID npc = UUID.randomUUID();

        assertEquals(ConversationRegistry.StartResult.STARTED, registry.start(player, npc));
        assertTrue(registry.isTalking(player));
        assertEquals(ConversationRegistry.StartResult.ALREADY_ACTIVE, registry.start(player, npc));
        assertEquals(ConversationRegistry.StartResult.NPC_BUSY, registry.start(other, npc));

        clock.advance(Duration.ofSeconds(10));
        registry.touch(player);
        clock.advance(Duration.ofSeconds(25));
        assertTrue(registry.isTalking(player));

        clock.advance(Duration.ofSeconds(10));
        assertFalse(registry.isTalking(player));
        assertEquals(ConversationRegistry.StartResult.STARTED, registry.start(other, npc));

        registry.end(other);
        assertFalse(registry.isTalking(other));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
