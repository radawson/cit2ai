package net.cit2ai.companion;

import net.cit2ai.avatar.AvatarChatAddressing;

public final class CompanionChat {
    private CompanionChat() {
    }

    public static boolean addressed(String message, String companionName) {
        if (message == null) {
            return false;
        }
        String text = message.trim();
        String lower = text.toLowerCase();
        if (lower.startsWith("/ask ") || lower.equals("/ask")) {
            return false;
        }
        if (companionName == null || companionName.trim().length() < CompanionNames.MIN_LENGTH) {
            return false;
        }
        return AvatarChatAddressing.addressedToAvatar(text, companionName);
    }

    public static boolean canHear(
            boolean owner,
            boolean nearbyPlayersCanTalk,
            boolean sameWorld,
            double distance,
            double radius
    ) {
        if (owner) {
            return true;
        }
        if (!nearbyPlayersCanTalk) {
            return false;
        }
        return AvatarChatAddressing.inHearingRange(false, sameWorld, distance, radius);
    }
}
