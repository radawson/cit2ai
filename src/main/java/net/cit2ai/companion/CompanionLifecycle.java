package net.cit2ai.companion;

/**
 * Bukkit-free logout and login decisions for a persisted companion.
 */
public final class CompanionLifecycle {
    public enum LogoutAction {
        DESPAWN,
        PARK,
        NONE
    }

    public enum LoginAction {
        RESPAWN,
        RESUME,
        NONE
    }

    private CompanionLifecycle() {
    }

    public static LogoutAction onLogout(boolean spawned, CompanionSettings.LogoutBehavior behavior) {
        if (!spawned) {
            return LogoutAction.NONE;
        }
        if (behavior == CompanionSettings.LogoutBehavior.PARK) {
            return LogoutAction.PARK;
        }
        return LogoutAction.DESPAWN;
    }

    public static LoginAction onLogin(boolean hasRecord, boolean spawned, boolean parked) {
        if (!hasRecord) {
            return LoginAction.NONE;
        }
        if (parked && spawned) {
            return LoginAction.RESUME;
        }
        if (!spawned) {
            return LoginAction.RESPAWN;
        }
        return LoginAction.RESUME;
    }

    public static boolean canSummon(int existingForOwner, int maxPerPlayer) {
        int max = Math.max(1, maxPerPlayer);
        return existingForOwner < max;
    }
}
