package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarJobTest {
    @Test
    void jobMovesFromQueuedToRunningToArrived() {
        AvatarJob job = new AvatarJob(AvatarJob.Kind.WALK, "world", 1, 64, 2, null);
        assertEquals(AvatarJob.Status.QUEUED, job.status());
        assertTrue(job.transition(AvatarJob.Status.RUNNING, "started"));
        assertTrue(job.transition(AvatarJob.Status.ARRIVED, "arrived"));
        assertEquals(AvatarJob.Status.ARRIVED, job.status());
        assertFalse(job.transition(AvatarJob.Status.BLOCKED, "too late"));
    }

    @Test
    void blockedTimeoutAndCancelAreTerminal() {
        AvatarJob blocked = running();
        assertTrue(blocked.transition(AvatarJob.Status.BLOCKED, "stuck"));
        AvatarJob timed = running();
        assertTrue(timed.transition(AvatarJob.Status.TIMED_OUT, "timeout"));
        AvatarJob cancelled = running();
        assertTrue(cancelled.transition(AvatarJob.Status.CANCELLED, "stop"));
        assertTrue(blocked.status().terminal());
        assertTrue(timed.status().terminal());
        assertTrue(cancelled.status().terminal());
    }

    @Test
    void registryCancelsPreviousActiveJob() {
        AvatarJobRegistry registry = new AvatarJobRegistry();
        AvatarJob first = registry.start(new AvatarJob(AvatarJob.Kind.WALK, "world", 0, 64, 0, null));
        AvatarJob second = registry.start(new AvatarJob(AvatarJob.Kind.FLY, "world", 8, 80, 8, null));
        assertEquals(AvatarJob.Status.CANCELLED, first.status());
        assertEquals(AvatarJob.Status.RUNNING, second.status());
        assertEquals(second.id(), registry.active().id());
        registry.cancelActive("stop");
        assertEquals(AvatarJob.Status.CANCELLED, second.status());
    }

    private static AvatarJob running() {
        AvatarJob job = new AvatarJob(AvatarJob.Kind.WALK, "world", 0, 64, 0, null);
        job.transition(AvatarJob.Status.RUNNING, "started");
        return job;
    }
}
