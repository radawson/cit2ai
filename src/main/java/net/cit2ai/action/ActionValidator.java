package net.cit2ai.action;

import net.cit2ai.api.ActionRequest;
import net.cit2ai.api.ActionType;
import net.cit2ai.api.MemoryDraft;
import net.cit2ai.api.ValidatedAction;
import net.cit2ai.personality.NpcProfile;

import java.util.Locale;
import java.util.Set;

public final class ActionValidator {
    private static final Set<String> FORBIDDEN_TARGET_MARKERS = Set.of(
            "/", "console", "op ", "sudo", "give ", "minecraft:", "bukkit:"
    );

    private ActionValidator() {
    }

    public static ValidatedAction validate(ActionRequest request, NpcProfile profile) {
        String say = sanitizeSay(request.say());
        MemoryDraft memory = sanitizeMemory(request.memory());
        ActionType action = request.action() == null ? ActionType.NONE : request.action();
        String target = request.target() == null ? "" : request.target().trim();

        if (!profile.allows(action)) {
            return ValidatedAction.rejectToSpeech(say, memory, "action not allowed for this NPC");
        }
        if (looksUnsafe(target) || looksUnsafe(say)) {
            return ValidatedAction.rejectToSpeech(say, memory, "unsafe content rejected");
        }

        return switch (action) {
            case NONE, LOOK_AT_PLAYER, GIVE_INFO -> ValidatedAction.accept(say, action, "", memory);
            case FOLLOW -> ValidatedAction.accept(say, action, target.isBlank() ? "player" : target, memory);
            case WALK_TO -> {
                if (!profile.hasWaypoint(target)) {
                    yield ValidatedAction.rejectToSpeech(say, memory, "unknown waypoint");
                }
                yield ValidatedAction.accept(say, action, target, memory);
            }
            case EMOTE -> {
                String emote = target.isBlank() ? profile.defaultEmote() : target;
                if (emote == null || !profile.hasEmote(emote)) {
                    yield ValidatedAction.rejectToSpeech(say, memory, "unknown emote");
                }
                yield ValidatedAction.accept(say, action, emote, memory);
            }
        };
    }

    static String sanitizeSay(String say) {
        if (say == null || say.isBlank()) {
            return "...";
        }
        String cleaned = say.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.length() > 400) {
            cleaned = cleaned.substring(0, 400).trim();
        }
        return cleaned;
    }

    private static MemoryDraft sanitizeMemory(MemoryDraft memory) {
        if (memory == null) {
            return MemoryDraft.empty();
        }
        return new MemoryDraft(clip(memory.playerNote(), 240), clip(memory.worldFact(), 240));
    }

    private static String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replace('\n', ' ').trim();
        if (cleaned.length() > max) {
            return cleaned.substring(0, max).trim();
        }
        return cleaned;
    }

    static boolean looksUnsafe(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("/") || lower.contains(" /")) {
            return true;
        }
        for (String marker : FORBIDDEN_TARGET_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
