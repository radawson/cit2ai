package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowStallWatchTest {
    private static final CompanionMath.Point START = new CompanionMath.Point(-6.0, 88.6, -14.0);
    private static final long STALL_MS = 4000L;

    @Test
    void stallRetriesThenCatchesUpAfterTimeout() {
        FollowStallWatch watch = new FollowStallWatch();
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 55.0, false, 0L));
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 55.0, false, 3999L));
        assertEquals(FollowStallWatch.Action.RETRY_PATH, tick(watch, START, 55.0, false, 4000L));
        assertTrue(watch.retried());
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 55.0, false, 7999L));
        assertEquals(FollowStallWatch.Action.CATCH_UP, tick(watch, START, 55.0, false, 8000L));
    }

    @Test
    void progressResetsStallTimerAndRetry() {
        FollowStallWatch watch = new FollowStallWatch();
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 55.0, false, 0L));
        CompanionMath.Point closer = new CompanionMath.Point(-8.0, 88.6, -10.0);
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, closer, 50.0, false, 3000L));
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, closer, 50.0, false, 6999L));
        assertEquals(FollowStallWatch.Action.RETRY_PATH, tick(watch, closer, 50.0, false, 7000L));
        CompanionMath.Point advanced = new CompanionMath.Point(-12.0, 88.0, -4.0);
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, advanced, 44.0, false, 7500L));
        assertFalse(watch.retried());
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, advanced, 44.0, false, 11499L));
        assertEquals(FollowStallWatch.Action.RETRY_PATH, tick(watch, advanced, 44.0, false, 11500L));
    }

    @Test
    void failedPathRetriesOnceThenCatchesUp() {
        FollowStallWatch watch = new FollowStallWatch();
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 20.0, false, 0L));
        assertEquals(FollowStallWatch.Action.RETRY_PATH, tick(watch, START, 20.0, true, 1200L));
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 20.0, false, 1500L));
        assertEquals(FollowStallWatch.Action.CATCH_UP, tick(watch, START, 20.0, true, 2500L));
    }

    @Test
    void closingTheGapClearsTheWatch() {
        FollowStallWatch watch = new FollowStallWatch();
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 20.0, false, 0L));
        assertEquals(
                FollowStallWatch.Action.NONE,
                watch.update(START, 4.0, false, false, 5000L, STALL_MS)
        );
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 20.0, false, 5000L));
        assertEquals(FollowStallWatch.Action.NONE, tick(watch, START, 20.0, false, 8999L));
        assertEquals(FollowStallWatch.Action.RETRY_PATH, tick(watch, START, 20.0, false, 9000L));
    }

    @Test
    void pathFailedRequiresGraceAndActiveNavigation() {
        assertFalse(FollowStallWatch.pathFailed(false, false, 200L));
        assertTrue(FollowStallWatch.pathFailed(false, false, 1000L));
        assertFalse(FollowStallWatch.pathFailed(true, false, 5000L));
        assertFalse(FollowStallWatch.pathFailed(false, true, 5000L));
        assertTrue(FollowStallWatch.stillFar(12.0, 3.0));
        assertFalse(FollowStallWatch.stillFar(5.0, 3.0));
        assertEquals(0L, FollowStallWatch.idleMs(false, false, true, 0L, 1500L));
        assertEquals(1000L, FollowStallWatch.idleMs(false, false, true, 500L, 1500L));
        assertEquals(0L, FollowStallWatch.idleMs(true, false, true, 500L, 1500L));
    }

    private static FollowStallWatch.Action tick(
            FollowStallWatch watch,
            CompanionMath.Point avatar,
            double distance,
            boolean pathFailed,
            long nowMs
    ) {
        return watch.update(avatar, distance, true, pathFailed, nowMs, STALL_MS);
    }
}
