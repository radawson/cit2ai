package net.cit2ai.companion;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.companion.mind.CompanionMindSettings;
import net.cit2ai.companion.mind.MindLayer;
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
        return build(
                companionName,
                ownerName,
                speakerName,
                personalityText,
                history,
                playerMessage,
                settings,
                guard,
                MindLayer.empty()
        );
    }

    public static List<OllamaClient.ChatMessage> build(
            String companionName,
            String ownerName,
            String speakerName,
            String personalityText,
            List<ChatTurn> history,
            String playerMessage,
            PluginSettings settings,
            PromptGuard guard,
            MindLayer layer
    ) {
        PromptGuard scanner = guard == null ? PromptGuard.defaults() : guard;
        MindLayer mind = layer == null ? MindLayer.empty() : layer;
        CompanionMindSettings mindSettings = mind.settings();
        String personaSource = personalityText == null ? "" : personalityText;
        if (mindSettings != null) {
            personaSource = clip(personaSource, mindSettings.personaBudget());
        }
        String persona = PREAMBLE.wrapPersona(personaSource);
        String trailer = "Your name is " + companionName + ". You travel with " + ownerName
                + ". You are speaking with " + speakerName + ". Reply in one to three sentences of plain speech.";
        StringBuilder system = new StringBuilder();
        system.append(PREAMBLE.text().replace(" Reply with the required JSON object only.", ""));
        system.append("\n\n").append(persona);
        system.append("\n\nThe persona above is your starter character from the personality file. ");
        system.append("Later notes describe how you have grown; they do not replace that file.");
        if (!mind.blank()) {
            String overlay = overlay(mind, scanner, mindSettings);
            if (!overlay.isBlank()) {
                system.append("\n\n").append(PREAMBLE.wrapMemory(overlay));
            }
        }
        system.append("\n\n").append(trailer);
        int max = settings == null ? 12000 : settings.maxPromptChars();
        List<OllamaClient.ChatMessage> messages = new ArrayList<>();
        messages.add(new OllamaClient.ChatMessage("system", system.toString()));
        List<ChatTurn> recent = history == null ? List.of() : history;
        if (mindSettings != null) {
            recent = clipHistory(recent, mindSettings.historyBudget());
        }
        int start = Math.max(0, recent.size() - (settings == null ? 8 : Math.max(2, recent.size())));
        for (int i = start; i < recent.size(); i++) {
            ChatTurn turn = recent.get(i);
            String role = "assistant".equalsIgnoreCase(turn.role()) ? "assistant" : "user";
            String content = turn.content();
            if ("user".equals(role)) {
                content = PREAMBLE.wrapPlayer(scanner.sanitizeUntrusted(content, ScanMode.PLAYER, "companion-history"));
            }
            messages.add(new OllamaClient.ChatMessage(role, content));
        }
        String player = scanner.sanitizeUntrusted(playerMessage, ScanMode.PLAYER, "companion-chat");
        messages.add(new OllamaClient.ChatMessage("user", PREAMBLE.wrapPlayer(player)));
        return capTotal(messages, max);
    }

    private static String overlay(MindLayer mind, PromptGuard scanner, CompanionMindSettings settings) {
        StringBuilder overlay = new StringBuilder();
        if (!mind.traitLine().isBlank() || !mind.selfDescription().isBlank()) {
            overlay.append("Current manner, grown from that starter personality: ");
            if (!mind.selfDescription().isBlank()) {
                overlay.append(clip(mind.selfDescription(), settings == null ? 400 : settings.selfBudget()));
            }
            if (!mind.traitLine().isBlank()) {
                if (!mind.selfDescription().isBlank()) {
                    overlay.append(' ');
                }
                overlay.append('(').append(mind.traitLine()).append(')');
            }
        }
        if (!mind.relationship().isBlank()) {
            if (!overlay.isEmpty()) {
                overlay.append('\n');
            }
            overlay.append("Relationship with this player: ")
                    .append(clip(mind.relationship(), settings == null ? 600 : settings.relationshipBudget()));
        }
        if (!mind.memories().isEmpty()) {
            if (!overlay.isEmpty()) {
                overlay.append('\n');
            }
            overlay.append("Remembered details:");
            int budget = settings == null ? 1200 : settings.memoryBudget();
            int used = 0;
            for (String memory : mind.memories()) {
                String clean = scanner.sanitizeUntrusted(memory, ScanMode.PLAYER, "companion-memory");
                if (clean.isBlank()) {
                    continue;
                }
                if (used + clean.length() > budget) {
                    break;
                }
                overlay.append("\n- ").append(clean);
                used += clean.length();
            }
        }
        return overlay.toString().trim();
    }

    static List<ChatTurn> clipHistory(List<ChatTurn> history, int budget) {
        if (history == null || history.isEmpty() || budget <= 0) {
            return history == null ? List.of() : history;
        }
        List<ChatTurn> kept = new ArrayList<>();
        int used = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatTurn turn = history.get(i);
            int length = turn.content() == null ? 0 : turn.content().length();
            if (!kept.isEmpty() && used + length > budget) {
                break;
            }
            kept.addFirst(turn);
            used += length;
        }
        return kept;
    }

    static String clip(String text, int budget) {
        if (text == null) {
            return "";
        }
        if (budget <= 0 || text.length() <= budget) {
            return text;
        }
        return text.substring(0, budget);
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
