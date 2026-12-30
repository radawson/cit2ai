package net.cit2ai.ollama;

import net.cit2ai.api.BrainRequest;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.ScanMode;
import net.cit2ai.safety.SystemPreamble;

import java.util.ArrayList;
import java.util.List;

public final class PromptBuilder {
    private static final SystemPreamble PREAMBLE = SystemPreamble.load();

    private PromptBuilder() {
    }

    public static List<OllamaClient.ChatMessage> build(BrainRequest request, PluginSettings settings) {
        return build(request, settings, PromptGuard.defaults());
    }

    public static List<OllamaClient.ChatMessage> build(BrainRequest request, PluginSettings settings, PromptGuard guard) {
        PromptGuard scanner = guard == null ? PromptGuard.defaults() : guard;
        List<OllamaClient.ChatMessage> messages = new ArrayList<>();
        StringBuilder system = new StringBuilder();
        system.append(PREAMBLE.text()).append("\n\n");
        system.append(request.systemPrompt() == null ? "" : request.systemPrompt().trim()).append("\n\n");

        StringBuilder memory = new StringBuilder();
        if (request.relationshipNote() != null && !request.relationshipNote().isBlank()) {
            memory.append("Relationship with this player:\n")
                    .append(scanner.sanitizeUntrusted(request.relationshipNote().trim(), ScanMode.PLAYER, "relationship"))
                    .append("\n\n");
        }
        if (request.memories() != null && !request.memories().isEmpty()) {
            memory.append("Relevant memories:\n");
            for (MemoryRecord record : request.memories()) {
                memory.append("- [").append(record.scope().name().toLowerCase()).append("] ")
                        .append(scanner.sanitizeUntrusted(record.content(), ScanMode.PLAYER, "memory"))
                        .append("\n");
            }
            memory.append("\n");
        }
        String wrappedMemory = PREAMBLE.wrapMemory(memory.toString());
        if (!wrappedMemory.isBlank()) {
            system.append(wrappedMemory).append("\n\n");
        }
        system.append("You are speaking with player ").append(request.playerName()).append(".");
        messages.add(new OllamaClient.ChatMessage("system", clip(system.toString(), settings.maxPromptChars())));

        if (request.history() != null) {
            int start = Math.max(0, request.history().size() - settings.maxHistoryTurns());
            for (int i = start; i < request.history().size(); i++) {
                ChatTurn turn = request.history().get(i);
                String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
                String content = turn.content();
                if ("user".equals(role)) {
                    content = PREAMBLE.wrapPlayer(scanner.sanitizeUntrusted(content, ScanMode.PLAYER, "history"));
                }
                messages.add(new OllamaClient.ChatMessage(role, content));
            }
        }
        String player = scanner.sanitizeUntrusted(request.playerMessage(), ScanMode.PLAYER, "player-chat");
        messages.add(new OllamaClient.ChatMessage("user", PREAMBLE.wrapPlayer(player)));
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
