package net.cit2ai.avatar;

import java.util.List;
import java.util.Locale;

/**
 * Who may give items to the avatar, take them back, or inspect the inventory.
 */
public final class AvatarInventoryAccess {
    public enum GiveScope {
        ANYONE,
        COMPANION,
        LIST
    }

    private AvatarInventoryAccess() {
    }

    public static GiveScope parseGiveScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return GiveScope.ANYONE;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "companion", "companion-only", "companion_only" -> GiveScope.COMPANION;
            case "list", "allowlist", "allow-list" -> GiveScope.LIST;
            default -> GiveScope.ANYONE;
        };
    }

    public static boolean canGive(
            GiveScope scope,
            boolean companion,
            boolean hasGivePermission,
            boolean admin,
            String playerName,
            List<String> allowList
    ) {
        if (admin) {
            return true;
        }
        if (!hasGivePermission) {
            return false;
        }
        GiveScope safe = scope == null ? GiveScope.ANYONE : scope;
        return switch (safe) {
            case ANYONE -> true;
            case COMPANION -> companion;
            case LIST -> named(playerName, allowList);
        };
    }

    public static boolean canTake(boolean companion, boolean hasTakePermission, boolean admin) {
        return admin || companion || hasTakePermission;
    }

    public static boolean canView(boolean companion, boolean hasViewPermission, boolean admin) {
        return admin || companion || hasViewPermission;
    }

    public static boolean canEquip(boolean companion, boolean hasEquipPermission, boolean admin) {
        return admin || companion || hasEquipPermission;
    }

    private static boolean named(String playerName, List<String> allowList) {
        if (playerName == null || playerName.isBlank() || allowList == null) {
            return false;
        }
        for (String allowed : allowList) {
            if (allowed != null && allowed.equalsIgnoreCase(playerName.trim())) {
                return true;
            }
        }
        return false;
    }
}
