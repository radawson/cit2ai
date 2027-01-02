package net.cit2ai.companion;

import net.cit2ai.TestSettings;
import net.cit2ai.ollama.OllamaClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionPromptTest {
    @Test
    void promptUsesPersonalityAndAsksForPlainSpeech() {
        List<OllamaClient.ChatMessage> messages = CompanionPrompt.build(
                "Scout",
                "Rick",
                "Rick",
                "You are a helpful trail companion.",
                List.of(),
                "What is over that ridge?",
                TestSettings.create("http://127.0.0.1:11434"),
                null
        );
        String system = messages.getFirst().content();
        assertTrue(system.contains("You are a helpful trail companion."));
        assertTrue(system.contains("Your name is Scout"));
        assertTrue(system.contains("plain speech"));
        assertFalse(system.contains("Reply with the required JSON object only."));
        assertTrue(messages.getLast().content().contains("What is over that ridge?"));
    }

    @Test
    void latestPlayerMessageAppearsOnce() {
        List<OllamaClient.ChatMessage> messages = CompanionPrompt.build(
                "Scout",
                "Rick",
                "Rick",
                "You are a helpful trail companion.",
                List.of(),
                "What is over that ridge?",
                TestSettings.create("http://127.0.0.1:11434"),
                null
        );
        long matches = messages.stream().filter(message -> message.content().contains("What is over that ridge?")).count();
        assertEquals(1, matches);
    }

    @Test
    void promptDropsOldestHistoryToStayWithinBudget() {
        List<net.cit2ai.api.ChatTurn> history = new java.util.ArrayList<>();
        java.util.UUID npc = java.util.UUID.randomUUID();
        java.util.UUID player = java.util.UUID.randomUUID();
        for (int i = 0; i < 6; i++) {
            history.add(new net.cit2ai.api.ChatTurn(
                    i + 1L,
                    npc,
                    player,
                    i % 2 == 0 ? "user" : "assistant",
                    "history-turn-" + i + "-" + "x".repeat(800),
                    java.time.Instant.now()
            ));
        }
        List<OllamaClient.ChatMessage> messages = CompanionPrompt.build(
                "Scout",
                "Rick",
                "Rick",
                "You are a helpful trail companion.",
                history,
                "What is over that ridge?",
                TestSettings.create("http://127.0.0.1:11434"),
                null
        );
        int total = messages.stream().mapToInt(message -> message.content().length()).sum();
        assertTrue(total <= TestSettings.create("http://127.0.0.1:11434").maxPromptChars());
        assertTrue(messages.getLast().content().contains("What is over that ridge?"));
        assertFalse(messages.stream().anyMatch(message -> message.content().contains("history-turn-0-")));
    }

    @Test
    void personalityFileStaysTheAnchorWhenMindLayersAreAdded() {
        List<OllamaClient.ChatMessage> messages = CompanionPrompt.build(
                "Scout",
                "Rick",
                "Rick",
                "You are a helpful trail companion.",
                List.of(),
                "What is over that ridge?",
                TestSettings.create("http://127.0.0.1:11434"),
                null,
                new net.cit2ai.companion.mind.MindLayer(
                        "You are quite warm.",
                        "warmth=0.74",
                        "Travel partners. Trust 0.70, affinity 0.80.",
                        List.of("Likes river stones"),
                        net.cit2ai.companion.mind.CompanionMindSettings.defaults()
                )
        );
        String system = messages.getFirst().content();
        assertTrue(system.contains("You are a helpful trail companion."));
        assertTrue(system.contains("starter character from the personality file"));
        assertTrue(system.contains("You are quite warm."));
        assertTrue(system.contains("Likes river stones"));
        assertTrue(system.indexOf("You are a helpful trail companion.") < system.indexOf("You are quite warm."));
    }
}
