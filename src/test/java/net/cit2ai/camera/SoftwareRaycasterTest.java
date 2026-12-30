package net.cit2ai.camera;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoftwareRaycasterTest {
    @Test
    void lookingDownHitsTheFloorInsteadOfSky() {
        VoxelView world = new FlatWorld();
        SoftwareRaycaster raycaster = new SoftwareRaycaster(world, TextureAtlas.empty(), 32, 20, 70);
        CameraMath.Vec3 down = CameraMath.lookDirection(0, 90);
        int color = raycaster.trace(0.5, 66.0, 0.5, down);
        int sky = raycaster.trace(0.5, 66.0, 0.5, CameraMath.lookDirection(0, -90));
        assertNotEquals(sky, color);
        int green = (color >> 8) & 0xFF;
        assertTrue(green > 60);
    }

    @Test
    void waterInFrontOfStoneIsNotFullyOpaque() {
        SoftwareRaycaster throughWater = new SoftwareRaycaster(new WaterOverStoneWorld(), TextureAtlas.empty(), 32, 20, 70);
        SoftwareRaycaster solidWater = new SoftwareRaycaster(new SolidWaterWorld(), TextureAtlas.empty(), 32, 20, 70);
        CameraMath.Vec3 down = CameraMath.lookDirection(0, 90);
        int mixed = throughWater.trace(0.5, 67.0, 0.5, down);
        int opaque = solidWater.trace(0.5, 67.0, 0.5, down);
        assertNotEquals(opaque, mixed);
    }

    @Test
    void cameraStartingInWaterStillSeesThrough() {
        SoftwareRaycaster raycaster = new SoftwareRaycaster(new WaterOverStoneWorld(), TextureAtlas.empty(), 32, 20, 70);
        CameraMath.Vec3 down = CameraMath.lookDirection(0, 90);
        int fromWater = raycaster.trace(0.5, 65.5, 0.5, down);
        int fromAir = raycaster.trace(0.5, 67.0, 0.5, down);
        int sky = raycaster.trace(0.5, 67.0, 0.5, CameraMath.lookDirection(0, -90));
        assertNotEquals(sky, fromWater);
        assertNotEquals(0, fromWater);
        assertTrue(((fromWater >> 8) & 0xFF) > 20);
        assertNotEquals(fromAir, sky);
    }

    @Test
    void rendersConfiguredResolution() {
        SoftwareRaycaster raycaster = new SoftwareRaycaster(new FlatWorld(), TextureAtlas.empty(), 24, 12, 70);
        BufferedImage image = raycaster.render(0.5, 66.0, 0.5, 0, 20, 32, 18);
        assertTrue(image.getWidth() == 32 && image.getHeight() == 18);
    }

    private static final class FlatWorld implements VoxelView {
        @Override
        public int minY() {
            return -64;
        }

        @Override
        public int maxY() {
            return 320;
        }

        @Override
        public Sample sample(int x, int y, int z) {
            if (y == 64) {
                return new Sample("GRASS_BLOCK", false, false, false, 15, 0, BlockAppearance.argb("GRASS_BLOCK"));
            }
            if (y < 64) {
                return new Sample("DIRT", false, false, false, 0, 0, BlockAppearance.argb("DIRT"));
            }
            return Sample.empty();
        }
    }

    private static final class WaterOverStoneWorld implements VoxelView {
        @Override
        public int minY() {
            return -64;
        }

        @Override
        public int maxY() {
            return 320;
        }

        @Override
        public Sample sample(int x, int y, int z) {
            if (y == 65) {
                return new Sample("WATER", false, true, true, 15, 0, BlockAppearance.argb("WATER"));
            }
            if (y == 64) {
                return new Sample("STONE", false, false, false, 0, 0, BlockAppearance.argb("STONE"));
            }
            if (y < 64) {
                return new Sample("DIRT", false, false, false, 0, 0, BlockAppearance.argb("DIRT"));
            }
            return Sample.empty();
        }
    }

    private static final class SolidWaterWorld implements VoxelView {
        @Override
        public int minY() {
            return -64;
        }

        @Override
        public int maxY() {
            return 320;
        }

        @Override
        public Sample sample(int x, int y, int z) {
            if (y <= 65) {
                return new Sample("WATER", false, true, true, 15, 0, BlockAppearance.argb("WATER"));
            }
            return Sample.empty();
        }
    }
}
