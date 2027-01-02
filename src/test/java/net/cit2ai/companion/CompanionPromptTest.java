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
}
