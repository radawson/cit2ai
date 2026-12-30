package net.cit2ai.avatar;

import java.util.Locale;

public final class AvatarChatAddressing {
    private AvatarChatAddressing() {
    }

    public static boolean addressedToAvatar(String message, String avatarName) {
        if (message == null || message.isBlank() || avatarName == null || avatarName.isBlank()) {
            return false;
        }
        String text = message.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        String name = avatarName.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("/ask ") || lower.equals("/ask")) {
            return true;
        }
        if (lower.startsWith(name + " ") || lower.startsWith(name + ",") || lower.startsWith(name + ":")
                || lower.equals(name)) {
            return true;
        }
        return lower.contains("@" + name);
    }

    public static String stripAddress(String message, String avatarName) {
        if (message == null) {
            return "";
        }
        String text = message.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.startsWith("/ask")) {
            return text.length() <= 4 ? "" : text.substring(4).trim();
        }
        String name = avatarName == null ? "" : avatarName.trim();
        if (!name.isBlank()) {
            String named = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith(named)) {
                String rest = text.substring(name.length()).trim();
                if (rest.startsWith(",") || rest.startsWith(":")) {
                    rest = rest.substring(1).trim();
                }
                return rest;
            }
            int mention = lower.indexOf("@" + named);
            if (mention >= 0) {
                return (text.substring(0, mention) + text.substring(mention + name.length() + 1)).trim();
            }
        }
        return text;
    }
}
