package net.cit2ai.avatar;

import java.util.UUID;

/**
 * Restore, reload, and companion resume decisions that do not need Bukkit.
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
        boolean companion = liveCompanion || (saved != null && saved.companion());
        UUID companionId = liveCompanionId != null ? liveCompanionId : (saved == null ? null : saved.companionId());
        String companionName = notBlank(liveCompanionName)
                ? liveCompanionName
                : (saved == null || saved.companionName() == null ? "" : saved.companionName());
        if (!companion) {
            companionId = null;
            companionName = "";
        }
        return new Plan(
                true,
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

    private static Plan empty() {
        return new Plan(false, "", "", 0, 0, 0, 0, 0, false, AvatarSkin.defaults(), false, null, "");
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
