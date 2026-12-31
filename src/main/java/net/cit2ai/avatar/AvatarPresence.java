package net.cit2ai.avatar;

import java.util.UUID;

/**
 * Restore, reload, companion resume, and keep-loaded decisions that do not need Bukkit.
 * Restart restore keeps saved name, pose, skin, and companion target.
 * Reload applies current config name and skin while keeping location and companion.
 */
public final class AvatarPresence {
    private AvatarPresence() {
    }

    public enum CompanionMode {
        OFF,
        FOLLOWING,
        WAITING
    }

    public record Plan(
            boolean restore,
            UUID npcId,
            String name,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean flying,
            AvatarSkin skin,
            boolean companion,
            UUID companionId,
            String companionName
    ) {
        public CompanionMode companionMode(boolean targetOnline) {
            if (!companion || companionId == null) {
                return CompanionMode.OFF;
            }
            return targetOnline ? CompanionMode.FOLLOWING : CompanionMode.WAITING;
        }
    }

    public static Plan restore(AvatarState saved, boolean persist, boolean restoreOnEnable, String configDefaultName) {
        if (!persist || !restoreOnEnable || saved == null || !saved.spawned()) {
            return empty();
        }
        return new Plan(
                true,
                saved.npcId(),
                AvatarNames.displayName(saved.name(), null, saved.name(), configDefaultName),
                saved.world(),
                saved.x(),
                saved.y(),
                saved.z(),
                saved.yaw(),
                saved.pitch(),
                saved.flying(),
                saved.skin(),
                saved.companion() && saved.companionId() != null,
                saved.companionId(),
                saved.companionName() == null ? "" : saved.companionName()
        );
    }

    public static Plan reload(
            AvatarState saved,
            String liveWorld,
            Double liveX,
            Double liveY,
            Double liveZ,
            Float liveYaw,
            Float livePitch,
            boolean liveFlying,
            boolean liveCompanion,
            UUID liveCompanionId,
            String liveCompanionName,
            String configName,
            AvatarSkin configSkin
    ) {
        boolean hasLive = liveWorld != null && !liveWorld.isBlank() && liveX != null && liveY != null && liveZ != null;
        boolean hasSaved = saved != null && saved.spawned() && saved.world() != null && !saved.world().isBlank();
        if (!hasLive && !hasSaved) {
            return empty();
        }
        String world = hasLive ? liveWorld : saved.world();
        double x = hasLive ? liveX : saved.x();
        double y = hasLive ? liveY : saved.y();
        double z = hasLive ? liveZ : saved.z();
        float yaw = hasLive && liveYaw != null ? liveYaw : (saved == null ? 0f : saved.yaw());
        float pitch = hasLive && livePitch != null ? livePitch : (saved == null ? 0f : saved.pitch());
        boolean flying = hasLive ? liveFlying : saved != null && saved.flying();
        boolean companion = liveCompanion;
        UUID companionId = liveCompanion ? liveCompanionId : null;
        String companionName = liveCompanion && notBlank(liveCompanionName) ? liveCompanionName : "";
        UUID npcId = saved == null ? null : saved.npcId();
        return new Plan(
                true,
                npcId,
                AvatarNames.displayName(configName, null, saved == null ? null : saved.name(), configName),
                world,
                x,
                y,
                z,
                yaw,
                pitch,
                flying,
                configSkin == null ? AvatarSkin.defaults() : configSkin,
                companion && companionId != null,
                companionId,
                companionName
        );
    }

    public static CompanionMode afterQuit(boolean companion, UUID target, UUID quit) {
        if (!companion || target == null || quit == null || !target.equals(quit)) {
            return companion && target != null ? CompanionMode.FOLLOWING : CompanionMode.OFF;
        }
        return CompanionMode.WAITING;
    }

    public static CompanionMode afterJoin(boolean companion, UUID target, UUID joined) {
        if (!companion || target == null) {
            return CompanionMode.OFF;
        }
        if (joined != null && target.equals(joined)) {
            return CompanionMode.FOLLOWING;
        }
        return CompanionMode.WAITING;
    }

    public static boolean holdFollowTickets(CompanionMode mode) {
        return mode == CompanionMode.FOLLOWING;
    }

    public static boolean idleInPlace(CompanionMode mode) {
        return mode == CompanionMode.WAITING;
    }

    /**
     * Persist plus last spawned means the avatar is meant to stay in the world.
     * Explicit despawn clears lastSpawned.
     */
    public static boolean meantToStaySpawned(boolean lastSpawned, boolean persist) {
        return lastSpawned && persist;
    }

    /**
     * Keep plugin chunk tickets while the persisted avatar is spawned and
     * keep-loaded is on. Otherwise tickets follow the old active/idle rule.
     */
    public static boolean holdChunkTickets(
            boolean lastSpawned,
            boolean persist,
            boolean keepLoaded,
            boolean active
    ) {
        if (meantToStaySpawned(lastSpawned, persist) && keepLoaded) {
            return true;
        }
        return active;
    }

    /**
     * Citizens KEEP_CHUNK_LOADED guard for a persisted avatar that should stay loaded.
     */
    public static boolean keepCitizensChunkLoaded(boolean persist, boolean keepLoaded) {
        return persist && keepLoaded;
    }

    /**
     * Respawn when the avatar should still be in the world, the NPC exists, and
     * it is not spawned. keep-loaded off waits until the avatar is active again.
     */
    public static boolean shouldRespawn(
            boolean lastSpawned,
            boolean persist,
            boolean npcExists,
            boolean npcSpawned,
            boolean keepLoaded,
            boolean active
    ) {
        if (!meantToStaySpawned(lastSpawned, persist) || !npcExists || npcSpawned) {
            return false;
        }
        return keepLoaded || active;
    }

    private static Plan empty() {
        return new Plan(false, null, "", "", 0, 0, 0, 0, 0, false, AvatarSkin.defaults(), false, null, "");
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
