package net.cit2ai.avatar;

import java.util.UUID;

public record AvatarState(
        UUID npcId,
        int npcNumericId,
        String name,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        boolean flying,
        boolean spawned,
        long updatedAt,
        boolean companion,
        UUID companionId,
        String companionName,
        AvatarSkin skin
) {
    public AvatarState {
        companionName = companionName == null ? "" : companionName;
        skin = skin == null ? AvatarSkin.defaults() : skin;
        if (!companion) {
            companionId = null;
            companionName = "";
        }
    }

    public AvatarState(
            UUID npcId,
            int npcNumericId,
            String name,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean flying,
            boolean spawned,
            long updatedAt
    ) {
        this(npcId, npcNumericId, name, world, x, y, z, yaw, pitch, flying, spawned, updatedAt,
                false, null, "", AvatarSkin.defaults());
    }
}
