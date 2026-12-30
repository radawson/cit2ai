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
        long updatedAt
) {
}
