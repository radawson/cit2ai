package net.cit2ai.avatar;

/**
 * Bukkit-free stall detection for avatar follow and companion navigation.
 * Progress toward the target, or movement of the avatar, resets the stall timer.
 * A stall retries the path once, then asks for a catch-up teleport.
 */
public final class FollowStallWatch {
    public static final double PROGRESS_BLOCKS = 0.75;
    public static final long PATH_FAIL_GRACE_MS = 1000L;
    public static final long DEFAULT_STALL_MS = 4000L;

    public enum Action {
        NONE,
        RETRY_PATH,
        CATCH_UP
    }

    private boolean armed;
    private boolean retried;
    private CompanionMath.Point lastAvatar;
    private double lastDistance = Double.POSITIVE_INFINITY;
    private long lastProgressMs;

    public void reset() {
        armed = false;
        retried = false;
        lastAvatar = null;
        lastDistance = Double.POSITIVE_INFINITY;
        lastProgressMs = 0L;
    }

    public boolean retried() {
        return retried;
    }

    public Action update(
            CompanionMath.Point avatar,
            double distance,
            boolean stillFar,
            boolean pathFailed,
            long nowMs,
            long stallMs
    ) {
        long window = stallMs <= 0L ? DEFAULT_STALL_MS : stallMs;
        if (!stillFar || avatar == null) {
            reset();
            return Action.NONE;
        }
        if (!armed) {
            markProgress(avatar, distance, nowMs);
            armed = true;
            return Action.NONE;
        }
        if (madeProgress(avatar, distance)) {
            markProgress(avatar, distance, nowMs);
            retried = false;
            return Action.NONE;
        }
        boolean stalled = pathFailed || nowMs - lastProgressMs >= window;
        if (!stalled) {
            return Action.NONE;
        }
        if (!retried) {
            retried = true;
            lastProgressMs = nowMs;
            return Action.RETRY_PATH;
        }
        if (pathFailed || nowMs - lastProgressMs >= window) {
            return Action.CATCH_UP;
        }
        return Action.NONE;
    }

    public static boolean pathFailed(boolean navigating, boolean paused, long idleMs) {
        return !navigating && !paused && idleMs >= PATH_FAIL_GRACE_MS;
    }

    /**
     * Idle time while a far follow path is inactive. Automatic repaths must not
     * reset this clock, or the failure grace never expires.
     */
    public static long idleMs(boolean navigating, boolean paused, boolean stillFar, long idleSinceMs, long nowMs) {
        if (!stillFar || navigating || paused || idleSinceMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, nowMs - idleSinceMs);
    }

    public static boolean stillFar(double distance, double spacing) {
        return distance > CompanionMath.holdOuter(spacing);
    }

    private boolean madeProgress(CompanionMath.Point avatar, double distance) {
        if (lastDistance - distance >= PROGRESS_BLOCKS) {
            return true;
        }
        return lastAvatar != null && lastAvatar.distance(avatar) >= PROGRESS_BLOCKS;
    }

    private void markProgress(CompanionMath.Point avatar, double distance, long nowMs) {
        lastAvatar = avatar;
        lastDistance = distance;
        lastProgressMs = nowMs;
    }
}
