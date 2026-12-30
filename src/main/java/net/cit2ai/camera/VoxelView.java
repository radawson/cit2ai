package net.cit2ai.camera;

public interface VoxelView {
    int minY();

    int maxY();

    Sample sample(int x, int y, int z);

    record Sample(
            String material,
            boolean air,
            boolean liquid,
            boolean translucent,
            int skyLight,
            int blockLight,
            int argb
    ) {
        public static Sample empty() {
            return new Sample("AIR", true, false, true, 15, 0, 0);
        }

        public static Sample unloaded() {
            return new Sample("UNLOADED", true, false, true, 15, 0, 0);
        }

        public boolean occludes() {
            return !air && !translucent && !liquid;
        }
    }
}
