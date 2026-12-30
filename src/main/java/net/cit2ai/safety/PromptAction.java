package net.cit2ai.safety;

import java.util.Locale;

public enum PromptAction {
    BLOCK,
    STRIP,
    WARN;

    public static PromptAction fromConfig(String raw, PromptAction fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "block" -> BLOCK;
            case "strip" -> STRIP;
            case "warn" -> WARN;
            default -> fallback;
        };
    }

    public String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
