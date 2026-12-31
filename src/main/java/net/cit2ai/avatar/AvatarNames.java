package net.cit2ai.avatar;

/**
 * Avatar naming: config supplies the default only when a spawn omits a name.
 * Speech labels use the spawned NPC name that is persisted with avatar state.
 */
public final class AvatarNames {
    private AvatarNames() {
    }

    public static String resolveSpawnName(String requested, String existing, String configDefault) {
        if (notBlank(requested)) {
            return requested.trim();
        }
        if (notBlank(existing)) {
            return existing.trim();
        }
        return fallback(configDefault);
    }

    public static String displayName(String spawned, String npcName, String persisted, String configDefault) {
        if (notBlank(spawned)) {
            return spawned.trim();
        }
        if (notBlank(npcName)) {
            return npcName.trim();
        }
        if (notBlank(persisted)) {
            return persisted.trim();
        }
        return fallback(configDefault);
    }

    public static String requestedCommandName(String[] args) {
        if (args == null || args.length < 3) {
            return null;
        }
        if (args.length >= 6 && !LocationParser.isNumber(args[args.length - 1])) {
            return args[args.length - 1];
        }
        if (args.length < 6 && !LocationParser.isNumber(args[2])) {
            return args[2];
        }
        return null;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String fallback(String configDefault) {
        return notBlank(configDefault) ? configDefault.trim() : "Guide";
    }
}
