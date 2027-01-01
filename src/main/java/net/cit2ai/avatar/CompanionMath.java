package net.cit2ai.avatar;

/**
 * Companion follow geometry: stand behind the player, catch up when far, and
 * step aside when the player is in a doorway. Follow stance uses a spacing
 * band with hysteresis so the avatar holds still when already at a comfortable
 * distance.
 */
public final class CompanionMath {
    public static final double HOLD_BAND = 2.0;
    public static final double HYSTERESIS = 0.75;
    public static final double RETARGET_BLOCKS = 1.0;

    public enum FollowStance {
        HOLD,
        STEP_BACK,
        APPROACH,
        CATCH_UP
    }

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

    /**
     * Catch-up distance used by plain follow. A missing or non-positive follow
     * value falls back to the companion setting so both modes recover the same way.
     */
    public static double followCatchUpDistance(double followCatchUpDistance, double companionCatchUpDistance) {
        if (followCatchUpDistance > 0.0 && Double.isFinite(followCatchUpDistance)) {
            return followCatchUpDistance;
        }
        if (companionCatchUpDistance > 0.0 && Double.isFinite(companionCatchUpDistance)) {
            return companionCatchUpDistance;
        }
        return 18.0;
    }

    public static boolean tooClose(double distance, double spacing) {
        return distance < holdInner(spacing);
    }

    public static double holdInner(double spacing) {
        return spacing <= 0.8 ? 3.0 : spacing;
    }

    public static double holdOuter(double spacing) {
        return holdInner(spacing) + HOLD_BAND;
    }

    public static double followMargin(double spacing) {
        double margin = holdInner(spacing);
        return margin <= 0.0 ? 3.0 : margin;
    }

    public static boolean targetMoved(Point previous, Point next) {
        if (previous == null || next == null) {
            return true;
        }
        return previous.distance(next) > RETARGET_BLOCKS;
    }

    public static FollowStance followStance(
            double distance,
            boolean sameWorld,
            double spacing,
            double catchUpDistance,
            FollowStance previous
    ) {
        if (shouldCatchUp(distance, sameWorld, catchUpDistance)) {
            return FollowStance.CATCH_UP;
        }
        double inner = holdInner(spacing);
        double outer = holdOuter(spacing);
        FollowStance prior = previous == null ? FollowStance.APPROACH : previous;
        if (prior == FollowStance.HOLD) {
            if (distance < inner - HYSTERESIS) {
                return FollowStance.STEP_BACK;
            }
            if (distance > outer + HYSTERESIS) {
                return FollowStance.APPROACH;
            }
            return FollowStance.HOLD;
        }
        if (prior == FollowStance.STEP_BACK) {
            if (distance >= inner && distance <= outer) {
                return FollowStance.HOLD;
            }
            if (distance > outer + HYSTERESIS) {
                return FollowStance.APPROACH;
            }
            return FollowStance.STEP_BACK;
        }
        if (distance < inner) {
            return FollowStance.STEP_BACK;
        }
        if (distance <= outer) {
            return FollowStance.HOLD;
        }
        return FollowStance.APPROACH;
    }

    public static float paceModifier(boolean sprinting, boolean flying, double walkSpeed, double flySpeed) {
        if (flying) {
            return (float) flySpeed;
        }
        double base = walkSpeed <= 0 ? 1.0 : walkSpeed;
        return (float) (sprinting ? base * 1.3 : base);
    }
}
