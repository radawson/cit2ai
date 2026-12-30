package net.cit2ai.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CameraMathTest {
    @Test
    void yawZeroLooksSouth() {
        CameraMath.Vec3 dir = CameraMath.lookDirection(0, 0);
        assertEquals(0.0, dir.x(), 1.0e-6);
        assertEquals(0.0, dir.y(), 1.0e-6);
        assertEquals(1.0, dir.z(), 1.0e-6);
    }

    @Test
    void yawNinetyLooksWest() {
        CameraMath.Vec3 dir = CameraMath.lookDirection(90, 0);
        assertEquals(-1.0, dir.x(), 1.0e-6);
        assertEquals(0.0, dir.y(), 1.0e-6);
        assertEquals(0.0, dir.z(), 1.0e-6);
    }

    @Test
    void pitchLooksUpAndDown() {
        CameraMath.Vec3 up = CameraMath.lookDirection(0, -90);
        CameraMath.Vec3 down = CameraMath.lookDirection(0, 90);
        assertEquals(1.0, up.y(), 1.0e-6);
        assertEquals(-1.0, down.y(), 1.0e-6);
    }

    @Test
    void lookAtComputesYawAndPitch() {
        CameraMath.LookAngles south = CameraMath.lookAt(0, 64, 0, 0, 64, 10);
        assertEquals(0.0, south.yaw(), 0.01);
        assertEquals(0.0, south.pitch(), 0.01);

        CameraMath.LookAngles west = CameraMath.lookAt(0, 64, 0, -10, 64, 0);
        assertEquals(90.0, west.yaw(), 0.01);

        CameraMath.LookAngles down = CameraMath.lookAt(0, 70, 0, 0, 64, 0);
        assertTrue(down.pitch() > 80);
    }

    @Test
    void centerPixelRayMatchesLookDirection() {
        CameraMath.Vec3 look = CameraMath.lookDirection(45, -10);
        CameraMath.Vec3 ray = CameraMath.pixelRay(45, -10, 70, 1280, 720, 639, 359);
        assertEquals(look.x(), ray.x(), 0.02);
        assertEquals(look.y(), ray.y(), 0.02);
        assertEquals(look.z(), ray.z(), 0.02);
    }
}
