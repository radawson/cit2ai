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
        if (isServerBroadcastCommand(text)) {
            return false;
        }
        if (lower.startsWith("/ask ") || lower.equals("/ask")) {
            return true;
        }
        if (lower.startsWith(name + " ") || lower.startsWith(name + ",") || lower.startsWith(name + ":")
                || lower.equals(name)) {
            return true;
        }
        return mentionsName(lower, name);
    }

    public static boolean inHearingRange(
            boolean companionSpeaker,
            boolean sameWorld,
            double distance,
            double radius
    ) {
        if (companionSpeaker) {
            return true;
        }
        if (!sameWorld) {
            return false;
        }
        double limit = radius <= 0 ? 32.0 : radius;
        return distance <= limit;
    }

    public static boolean isServerBroadcastCommand(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.trim().toLowerCase(Locale.ROOT);
        return lower.equals("/say") || lower.startsWith("/say ");
    }

    private static boolean mentionsName(String lowerMessage, String lowerName) {
        String mention = "@" + lowerName;
        int from = 0;
        while (from <= lowerMessage.length() - mention.length()) {
            int at = lowerMessage.indexOf(mention, from);
            if (at < 0) {
                return false;
            }
            int after = at + mention.length();
            boolean startOk = at == 0 || !isNameChar(lowerMessage.charAt(at - 1));
            boolean endOk = after >= lowerMessage.length() || !isNameChar(lowerMessage.charAt(after));
            if (startOk && endOk) {
                return true;
            }
            from = at + 1;
        }
        return false;
    }

    private static boolean isNameChar(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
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
