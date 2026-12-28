package net.cit2ai.api;

import java.util.Locale;
import java.util.Optional;

public enum ActionType {
    NONE,
    LOOK_AT_PLAYER,
    WALK_TO,
    FOLLOW,
    EMOTE,
    GIVE_INFO;

    public String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<ActionType> fromWire(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.of(NONE);
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        for (ActionType type : values()) {
            if (type.wireName().equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
