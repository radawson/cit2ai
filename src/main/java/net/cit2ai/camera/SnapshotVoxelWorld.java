package net.cit2ai.camera;

import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;

import java.util.Map;

public final class SnapshotVoxelWorld implements VoxelView {
    private final Map<Long, ChunkSnapshot> chunks;
    private final int minY;
    private final int maxY;

    public SnapshotVoxelWorld(Map<Long, ChunkSnapshot> chunks, int minY, int maxY) {
        this.chunks = chunks;
        this.minY = minY;
        this.maxY = maxY;
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int maxY() {
        return maxY;
    }

    @Override
    public Sample sample(int x, int y, int z) {
        if (y < minY || y >= maxY) {
            return Sample.empty();
        }
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        ChunkSnapshot snapshot = chunks.get(chunkKey(chunkX, chunkZ));
        if (snapshot == null) {
            return Sample.unloaded();
        }
        int localX = x & 15;
        int localZ = z & 15;
        Material material = snapshot.getBlockType(localX, y, localZ);
        String name = material == null ? "AIR" : material.name();
        boolean air = BlockAppearance.isAir(name);
        int sky = 15;
        int block = 0;
        try {
            sky = snapshot.getBlockSkyLight(localX, y, localZ);
            block = snapshot.getBlockEmittedLight(localX, y, localZ);
        } catch (RuntimeException ignored) {
            // Light is optional on some snapshots.
        }
        return new Sample(
                name,
                air,
                BlockAppearance.isLiquid(name),
                BlockAppearance.isTranslucent(name),
                sky,
                block,
                BlockAppearance.argb(name)
        );
    }

    public static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }
}
