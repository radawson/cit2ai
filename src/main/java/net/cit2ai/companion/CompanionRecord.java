package net.cit2ai.companion;

import java.util.UUID;

public record CompanionRecord(
        UUID ownerId,
        UUID npcId,
        int npcNumericId,
        String name,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        boolean spawned,
        boolean parked,
        long updatedAt
) {
    public CompanionRecord {
        name = name == null || name.isBlank() ? "Companion" : name.trim();
        world = world == null ? "" : world;
    }

    public CompanionRecord withName(String next) {
        return new CompanionRecord(
                ownerId, npcId, npcNumericId, next, world, x, y, z, yaw, pitch, spawned, parked, System.currentTimeMillis()
        );
    }

    public CompanionRecord withSpawned(boolean nextSpawned, boolean nextParked) {
        return new CompanionRecord(
                ownerId, npcId, npcNumericId, name, world, x, y, z, yaw, pitch, nextSpawned, nextParked, System.currentTimeMillis()
        );
    }

    public CompanionRecord withPose(String nextWorld, double nextX, double nextY, double nextZ, float nextYaw, float nextPitch) {
        return new CompanionRecord(
                ownerId, npcId, npcNumericId, name, nextWorld, nextX, nextY, nextZ, nextYaw, nextPitch,
                spawned, parked, System.currentTimeMillis()
        );
    }
}
