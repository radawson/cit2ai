package net.cit2ai.avatar;

/**
 * Companion follow geometry: stand behind the player, catch up when far, and
 * step aside when the player is in a doorway.
 */
public final class CompanionMath {
    private CompanionMath() {
    }

    public record Point(double x, double y, double z) {
        public double distance(Point other) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    public static Point standBehind(Point player, float yawDegrees, double spacing) {
        double yaw = Math.toRadians(yawDegrees);
        double backX = Math.sin(yaw);
        double backZ = -Math.cos(yaw);
        return new Point(
                player.x + backX * spacing,
                player.y,
                player.z + backZ * spacing
        );
    }

    public static Point stepAside(Point doorway, float yawDegrees, double offset) {
        double yaw = Math.toRadians(yawDegrees);
        double sideX = -Math.cos(yaw);
        double sideZ = -Math.sin(yaw);
        return new Point(
                doorway.x + sideX * offset,
                doorway.y,
                doorway.z + sideZ * offset
        );
    }

    public static boolean shouldCatchUp(double distance, boolean sameWorld, double catchUpDistance) {
        return !sameWorld || distance >= catchUpDistance;
    }

    public static boolean tooClose(double distance, double spacing) {
        return distance < Math.max(1.2, spacing * 0.45);
    }

    public static float paceModifier(boolean sprinting, boolean flying, double walkSpeed, double flySpeed) {
        if (flying) {
            return (float) flySpeed;
        }
        double base = walkSpeed <= 0 ? 1.0 : walkSpeed;
        return (float) (sprinting ? base * 1.3 : base);
    }
}
