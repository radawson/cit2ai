package net.cit2ai.conversation;

import java.util.ArrayList;
import java.util.List;

/**
 * Considering, still-thinking, and timeout/error lines for one override level.
 * Empty lists mean "inherit from the next level".
 */
public record DelayMessageSet(
        List<String> considering,
        List<String> thinking,
        List<String> fallback
) {
    public DelayMessageSet {
        considering = copyClean(considering);
        thinking = copyClean(thinking);
        fallback = copyClean(fallback);
    }

    public static DelayMessageSet empty() {
        return new DelayMessageSet(List.of(), List.of(), List.of());
    }

    public static DelayMessageSet ofConsidering(String message) {
        return new DelayMessageSet(List.of(message), List.of(), List.of());
    }

    public boolean isEmpty() {
        return considering.isEmpty() && thinking.isEmpty() && fallback.isEmpty();
    }

    public boolean hasConsidering() {
        return !considering.isEmpty();
    }

    public boolean hasThinking() {
        return !thinking.isEmpty();
    }

    public boolean hasFallback() {
        return !fallback.isEmpty();
    }

    public DelayMessageSet withConsidering(List<String> messages) {
        return new DelayMessageSet(messages, thinking, fallback);
    }

    public DelayMessageSet withThinking(List<String> messages) {
        return new DelayMessageSet(considering, messages, fallback);
    }

    public DelayMessageSet withFallback(List<String> messages) {
        return new DelayMessageSet(considering, thinking, messages);
    }

    public DelayMessageSet append(Kind kind, String message) {
        if (message == null || message.isBlank()) {
            return this;
        }
        return switch (kind) {
            case CONSIDERING -> withConsidering(append(considering, message));
            case THINKING -> withThinking(append(thinking, message));
            case FALLBACK -> withFallback(append(fallback, message));
        };
    }

    public DelayMessageSet replace(Kind kind, List<String> messages) {
        return switch (kind) {
            case CONSIDERING -> withConsidering(messages);
            case THINKING -> withThinking(messages);
            case FALLBACK -> withFallback(messages);
        };
    }

    public DelayMessageSet clear(Kind kind) {
        return replace(kind, List.of());
    }

    public List<String> lines(Kind kind) {
        return switch (kind) {
            case CONSIDERING -> considering;
            case THINKING -> thinking;
            case FALLBACK -> fallback;
        };
    }

    public enum Kind {
        CONSIDERING,
        THINKING,
        FALLBACK;

        public static Kind parse(String raw) {
            if (raw == null) {
                return CONSIDERING;
            }
            return switch (raw.trim().toLowerCase()) {
                case "thinking", "still", "still-thinking", "followup", "follow-up" -> THINKING;
                case "fallback", "timeout", "error" -> FALLBACK;
                default -> CONSIDERING;
            };
        }

        public boolean matches(String raw) {
            if (raw == null) {
                return false;
            }
            String value = raw.trim().toLowerCase();
            return switch (this) {
                case CONSIDERING -> value.equals("considering") || value.equals("consider") || value.equals("delay");
                case THINKING -> value.equals("thinking") || value.equals("still")
                        || value.equals("still-thinking") || value.equals("followup") || value.equals("follow-up");
                case FALLBACK -> value.equals("fallback") || value.equals("timeout") || value.equals("error");
            };
        }
    }

    private static List<String> copyClean(List<String> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>();
        for (String line : source) {
            if (line != null && !line.isBlank()) {
                cleaned.add(line.trim());
            }
        }
        return List.copyOf(cleaned);
    }

    private static List<String> append(List<String> source, String message) {
        List<String> next = new ArrayList<>(source);
        next.add(message.trim());
        return next;
    }
}
