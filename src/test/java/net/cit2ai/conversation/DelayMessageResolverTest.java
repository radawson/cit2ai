package net.cit2ai.conversation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelayMessageResolverTest {
    @Test
    void npcOverrideBeatsPersonalityAndServer() {
        DelayMessageSet resolved = DelayMessageResolver.resolve(
                new DelayMessageSet(List.of("{name} squints at the horizon..."), List.of(), List.of("npc fallback")),
                new DelayMessageSet(List.of("file considering"), List.of("file thinking"), List.of("file fallback")),
                new DelayMessageSet(List.of("config considering"), List.of("config thinking"), List.of("config fallback")),
                new DelayMessageSet(List.of("server considering"), List.of("server thinking"), List.of("server fallback"))
        );

        assertEquals(List.of("{name} squints at the horizon..."), resolved.considering());
        assertEquals(List.of("file thinking"), resolved.thinking());
        assertEquals(List.of("npc fallback"), resolved.fallback());
    }

    @Test
    void personalityFileBeatsConfigThenServer() {
        DelayMessageSet resolved = DelayMessageResolver.resolve(
                DelayMessageSet.empty(),
                new DelayMessageSet(List.of(), List.of("file thinking"), List.of()),
                new DelayMessageSet(List.of("config considering"), List.of("config thinking"), List.of()),
                new DelayMessageSet(List.of("server considering"), List.of("server thinking"), List.of("server fallback"))
        );

        assertEquals(List.of("config considering"), resolved.considering());
        assertEquals(List.of("file thinking"), resolved.thinking());
        assertEquals(List.of("server fallback"), resolved.fallback());
    }

    @Test
    void placeholdersAndRandomPickAvoidImmediateRepeat() {
        assertEquals(
                "<gray>Blackbeard squints at Steve...</gray>",
                DelayMessageResolver.render("<gray>{name} squints at {player}...</gray>", "Blackbeard", "Steve")
        );
        assertEquals("Borin is considering...", DelayMessageResolver.render("{npc} is considering...", "Borin", "Alex"));

        List<String> lines = List.of("one", "two");
        String first = DelayMessageResolver.pick(lines, null);
        String second = DelayMessageResolver.pick(lines, first);
        assertTrue(lines.contains(first));
        assertTrue(lines.contains(second));
        assertEquals("two", DelayMessageResolver.pick(lines, "one"));
        assertEquals("one", DelayMessageResolver.pick(lines, "two"));
        assertEquals("only", DelayMessageResolver.pick(List.of("only"), "only"));
    }
}
