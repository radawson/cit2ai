package net.cit2ai.camera;

/**
 * Minecraft camera conventions: yaw 0 looks south (+Z), yaw 90 looks west (-X),
 * positive pitch looks down.
 */
public final class CameraMath {
    private CameraMath() {
    }

    public static Vec3 lookDirection(double yawDegrees, double pitchDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        double xz = Math.cos(pitch);
        return new Vec3(
                -Math.sin(yaw) * xz,
                -Math.sin(pitch),
                Math.cos(yaw) * xz
        ).normalize();
    }

    public static Vec3 rightDirection(double yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        return new Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw)).normalize();
    }

    public static Vec3 upDirection(Vec3 look, Vec3 right) {
        return right.cross(look).normalize();
    }

    public static Vec3 pixelRay(
            double yawDegrees,
            double pitchDegrees,
            double fovDegrees,
            int width,
            int height,
            int pixelX,
            int pixelY
    ) {
        Vec3 look = lookDirection(yawDegrees, pitchDegrees);
        Vec3 right = rightDirection(yawDegrees);
        Vec3 up = upDirection(look, right);
        double aspect = width / (double) height;
        double tanHalf = Math.tan(Math.toRadians(fovDegrees) * 0.5);
        double ndcX = ((pixelX + 0.5) / width) * 2.0 - 1.0;
        double ndcY = 1.0 - ((pixelY + 0.5) / height) * 2.0;
        return look
                .add(right.scale(ndcX * tanHalf * aspect))
                .add(up.scale(ndcY * tanHalf))
                .normalize();
    }

    public static LookAngles lookAt(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
        return new LookAngles(yaw, pitch);
    }

    public record Vec3(double x, double y, double z) {
        public Vec3 add(Vec3 other) {
            return new Vec3(x + other.x, y + other.y, z + other.z);
        }

        public Vec3 scale(double factor) {
            return new Vec3(x * factor, y * factor, z * factor);
        }

        public Vec3 cross(Vec3 other) {
            return new Vec3(
                    y * other.z - z * other.y,
                    z * other.x - x * other.z,
                    x * other.y - y * other.x
            );
        }

        public double length() {
            return Math.sqrt(x * x + y * y + z * z);
        }

        public Vec3 normalize() {
            double length = length();
            if (length < 1.0e-9) {
                return new Vec3(0.0, 0.0, 1.0);
            }
            return scale(1.0 / length);
        }
    }

    public record LookAngles(float yaw, float pitch) {
    }
}
