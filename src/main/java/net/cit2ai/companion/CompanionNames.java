package net.cit2ai.companion;

import java.util.Locale;

/**
 * Companion names are used as chat address prefixes, so they must be long enough
 * that ordinary sentences do not match them.
 */
public final class CompanionNames {
    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 16;

    private CompanionNames() {
    }

    public static String normalize(String raw, String fallback) {
        String value = raw == null ? "" : raw.trim();
        if (value.isBlank()) {
            value = fallback == null || fallback.isBlank() ? "Companion" : fallback.trim();
        }
        return value;
    }

    public static String rejectReason(String name, String avatarName) {
        String value = name == null ? "" : name.trim();
        if (value.length() < MIN_LENGTH) {
            return "Companion names must be at least " + MIN_LENGTH + " characters.";
        }
        if (value.length() > MAX_LENGTH) {
            return "Companion names must be at most " + MAX_LENGTH + " characters.";
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!(Character.isLetterOrDigit(ch) || ch == '_' || ch == ' ')) {
                return "Companion names may use letters, numbers, spaces, and underscores.";
            }
        }
        if (avatarName != null && !avatarName.isBlank() && value.equalsIgnoreCase(avatarName.trim())) {
            return "That name is already used by the assistant avatar.";
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.equals("ask") || lower.equals("cit2ai") || lower.equals("companion")) {
            if (!value.equals("Companion")) {
                return "That name is reserved.";
            }
        }
        return null;
    }
}
