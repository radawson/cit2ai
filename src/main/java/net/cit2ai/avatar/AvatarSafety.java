package net.cit2ai.avatar;

import java.util.Locale;
import java.util.Set;

/**
 * Control of the assistant avatar is limited to console, operators with the
 * avatar permission, and the authenticated localhost REST API. Town NPC chat
 * never reaches this gate.
 */
public final class AvatarSafety {
    public static final String PERMISSION = "cit2ai.admin.avatar";

    private static final Set<String> MUTATING = Set.of(
            "spawn", "despawn", "walk", "fly", "tp", "teleport", "look",
            "follow", "say", "snap", "stop"
    );

    private AvatarSafety() {
    }

    public static boolean canControl(boolean console, boolean operator, boolean hasAvatarPermission) {
        if (console) {
            return true;
        }
        return operator && hasAvatarPermission;
    }

    public static boolean chatMayCommandAvatar() {
        return false;
    }

    public static boolean townNpcMayCommandAvatar() {
        return false;
    }

    public static boolean isMutatingAction(String action) {
        if (action == null) {
            return false;
        }
        return MUTATING.contains(action.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean restBindAllowed(String bind) {
        if (bind == null) {
            return false;
        }
        String value = bind.trim().toLowerCase(Locale.ROOT);
        return value.equals("127.0.0.1") || value.equals("localhost") || value.equals("::1");
    }

    public static boolean restTokenPresent(String token) {
        return token != null && token.trim().length() >= 16;
    }
}
