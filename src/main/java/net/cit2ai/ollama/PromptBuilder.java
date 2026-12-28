package net.cit2ai.ollama;

import net.cit2ai.api.BrainRequest;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.config.PluginSettings;

import java.util.ArrayList;
import java.util.List;

public final class PromptBuilder {
    private PromptBuilder() {
    }

    public static List<OllamaClient.ChatMessage> build(BrainRequest request, PluginSettings settings) {
        List<OllamaClient.ChatMessage> messages = new ArrayList<>();
        StringBuilder system = new StringBuilder();
        system.append(request.systemPrompt() == null ? "" : request.systemPrompt().trim()).append("\n\n");
        if (request.relationshipNote() != null && !request.relationshipNote().isBlank()) {
            system.append("Relationship with this player:\n").append(request.relationshipNote().trim()).append("\n\n");
        }
        if (request.memories() != null && !request.memories().isEmpty()) {
            system.append("Relevant memories:\n");
            for (MemoryRecord memory : request.memories()) {
                system.append("- [").append(memory.scope().name().toLowerCase()).append("] ")
                        .append(memory.content()).append("\n");
            }
            system.append("\n");
        }
        system.append("You are speaking with player ").append(request.playerName()).append(".");
        messages.add(new OllamaClient.ChatMessage("system", clip(system.toString(), settings.maxPromptChars())));

        if (request.history() != null) {
            int start = Math.max(0, request.history().size() - settings.maxHistoryTurns());
            for (int i = start; i < request.history().size(); i++) {
                ChatTurn turn = request.history().get(i);
                String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
                messages.add(new OllamaClient.ChatMessage(role, turn.content()));
            }
        }
        messages.add(new OllamaClient.ChatMessage("user", request.playerMessage()));
        return capTotal(messages, settings.maxPromptChars());
    }

    private static List<OllamaClient.ChatMessage> capTotal(List<OllamaClient.ChatMessage> messages, int maxChars) {
        int total = messages.stream().mapToInt(message -> message.content().length()).sum();
        if (total <= maxChars || messages.size() <= 2) {
            return messages;
        }
        List<OllamaClient.ChatMessage> trimmed = new ArrayList<>();
        trimmed.add(messages.getFirst());
        int remaining = maxChars - messages.getFirst().content().length() - messages.getLast().content().length();
        List<OllamaClient.ChatMessage> middle = new ArrayList<>();
        for (int i = messages.size() - 2; i >= 1; i--) {
            OllamaClient.ChatMessage message = messages.get(i);
            if (remaining - message.content().length() < 0) {
                break;
            }
            middle.addFirst(message);
            remaining -= message.content().length();
        }
        trimmed.addAll(middle);
        trimmed.add(messages.getLast());
        return trimmed;
    }

    private static String clip(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max);
    }
}
