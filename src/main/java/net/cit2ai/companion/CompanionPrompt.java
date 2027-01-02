package net.cit2ai.companion;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.ollama.OllamaClient;
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.ScanMode;
import net.cit2ai.safety.SystemPreamble;

import java.util.ArrayList;
import java.util.List;

public final class CompanionPrompt {
    private static final SystemPreamble PREAMBLE = SystemPreamble.load();

    private CompanionPrompt() {
    }

    public static List<OllamaClient.ChatMessage> build(
            String companionName,
            String ownerName,
            String speakerName,
            String personalityText,
            List<ChatTurn> history,
            String playerMessage,
            PluginSettings settings,
            PromptGuard guard
    ) {
        PromptGuard scanner = guard == null ? PromptGuard.defaults() : guard;
        String persona = PREAMBLE.wrapPersona(personalityText == null ? "" : personalityText);
        String trailer = "Your name is " + companionName + ". You travel with " + ownerName
                + ". You are speaking with " + speakerName + ". Reply in one to three sentences of plain speech.";
        int max = settings == null ? 12000 : settings.maxPromptChars();
        List<OllamaClient.ChatMessage> messages = new ArrayList<>();
        messages.add(new OllamaClient.ChatMessage(
                "system",
                PREAMBLE.text().replace(" Reply with the required JSON object only.", "")
                        + "\n\n" + persona + "\n\n" + trailer
        ));
        if (history != null) {
            int start = Math.max(0, history.size() - (settings == null ? 8 : Math.max(2, history.size())));
            for (int i = start; i < history.size(); i++) {
                ChatTurn turn = history.get(i);
                String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
                String content = turn.content();
                if ("user".equals(role)) {
                    content = PREAMBLE.wrapPlayer(scanner.sanitizeUntrusted(content, ScanMode.PLAYER, "companion-history"));
                }
                messages.add(new OllamaClient.ChatMessage(role, content));
            }
        }
        String player = scanner.sanitizeUntrusted(playerMessage, ScanMode.PLAYER, "companion-chat");
        messages.add(new OllamaClient.ChatMessage("user", PREAMBLE.wrapPlayer(player)));
        return capTotal(messages, max);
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
}
