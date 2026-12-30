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
        String persona = sealedPersona(request.systemPrompt());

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
        String trailer = "You are speaking with player " + request.playerName() + ".";
        messages.add(new OllamaClient.ChatMessage("system", fitSystem(PREAMBLE.text(), persona, wrappedMemory, trailer, settings.maxPromptChars())));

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

    static String sealedPersona(String systemPrompt) {
        String text = systemPrompt == null ? "" : systemPrompt.trim();
        int begin = text.indexOf(SystemPreamble.PERSONA_BEGIN);
        int end = text.lastIndexOf(SystemPreamble.PERSONA_END);
        if (begin >= 0 && end > begin) {
            String before = text.substring(0, begin);
            String interior = text.substring(begin + SystemPreamble.PERSONA_BEGIN.length(), end);
            String after = text.substring(end + SystemPreamble.PERSONA_END.length());
            return before + SystemPreamble.PERSONA_BEGIN + "\n"
                    + SystemPreamble.escapeUntrusted(interior) + "\n"
                    + SystemPreamble.PERSONA_END + after;
        }
        return PREAMBLE.wrapPersona(text);
    }

    public static String fitSystem(String preamble, String persona, String memory, String trailer, int max) {
        String head = preamble == null ? "" : preamble.trim();
        String personaBlock = persona == null ? "" : persona.trim();
        String memoryBlock = memory == null ? "" : memory.trim();
        String tail = trailer == null ? "" : trailer.trim();
        String assembled = joinSystem(head, personaBlock, memoryBlock, tail);
        if (assembled.length() <= max) {
            return assembled;
        }

        String personaInterior = interior(personaBlock, SystemPreamble.PERSONA_BEGIN, SystemPreamble.PERSONA_END);
        String personaAfter = afterMarker(personaBlock, SystemPreamble.PERSONA_END);
        String memoryInterior = interior(memoryBlock, SystemPreamble.MEMORY_BEGIN, SystemPreamble.MEMORY_END);
        boolean hasPersona = personaBlock.contains(SystemPreamble.PERSONA_BEGIN) && personaBlock.contains(SystemPreamble.PERSONA_END);
        boolean hasMemory = !memoryBlock.isBlank()
                && memoryBlock.contains(SystemPreamble.MEMORY_BEGIN)
                && memoryBlock.contains(SystemPreamble.MEMORY_END);

        String fixedPersona = hasPersona
                ? SystemPreamble.PERSONA_BEGIN + "\n\n" + SystemPreamble.PERSONA_END + personaAfter
                : personaBlock;
        String fixedMemory = hasMemory
                ? SystemPreamble.MEMORY_BEGIN + "\n\n" + SystemPreamble.MEMORY_END
                : "";
        String fixed = joinSystem(head, fixedPersona, fixedMemory, tail);
        int budget = Math.max(0, max - fixed.length());

        String keptMemory = memoryInterior;
        String keptPersona = personaInterior;
        if (keptMemory.length() > budget) {
            keptMemory = keptMemory.substring(0, budget);
            keptPersona = "";
        } else {
            budget -= keptMemory.length();
            if (keptPersona.length() > budget) {
                keptPersona = keptPersona.substring(0, budget);
            }
        }

        String clippedPersona = hasPersona
                ? SystemPreamble.PERSONA_BEGIN + "\n" + keptPersona + "\n" + SystemPreamble.PERSONA_END + personaAfter
                : keptPersona;
        String clippedMemory = hasMemory
                ? SystemPreamble.MEMORY_BEGIN + "\n" + keptMemory + "\n" + SystemPreamble.MEMORY_END
                : "";
        return joinSystem(head, clippedPersona, clippedMemory, tail);
    }

    private static String joinSystem(String preamble, String persona, String memory, String trailer) {
        StringBuilder system = new StringBuilder();
        system.append(preamble).append("\n\n");
        system.append(persona).append("\n\n");
        if (memory != null && !memory.isBlank()) {
            system.append(memory).append("\n\n");
        }
        system.append(trailer);
        return system.toString();
    }

    private static String interior(String block, String begin, String end) {
        if (block == null) {
            return "";
        }
        int start = block.indexOf(begin);
        int stop = block.lastIndexOf(end);
        if (start < 0 || stop <= start) {
            return block;
        }
        return block.substring(start + begin.length(), stop).trim();
    }

    private static String afterMarker(String block, String end) {
        if (block == null) {
            return "";
        }
        int stop = block.lastIndexOf(end);
        if (stop < 0) {
            return "";
        }
        return block.substring(stop + end.length());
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
