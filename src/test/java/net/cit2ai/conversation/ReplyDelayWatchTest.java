package net.cit2ai.conversation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyDelayWatchTest {
    @Test
    void indicatorIsSkippedWhenReplyArrivesBeforeDelay() {
        ManualScheduler scheduler = new ManualScheduler();
        RecordingListener listener = new RecordingListener();
        ReplyDelayWatch watch = new ReplyDelayWatch(scheduler);

        watch.start(false, 1500L, 15000L, listener);
        scheduler.advance(1000L);
        watch.complete();
        scheduler.advance(20000L);

        assertTrue(listener.events.isEmpty());
        assertTrue(watch.done());
        assertFalse(watch.consideringShown());
    }

    @Test
    void indicatorShowsAfterDelayAndNeverAfterReply() {
        ManualScheduler scheduler = new ManualScheduler();
        RecordingListener listener = new RecordingListener();
        ReplyDelayWatch watch = new ReplyDelayWatch(scheduler);

        watch.start(false, 1500L, 15000L, listener);
        scheduler.advance(1500L);
        assertEquals(List.of("considering"), listener.events);

        watch.complete();
        scheduler.advance(20000L);
        assertEquals(List.of("considering"), listener.events);
        assertFalse(watch.followupShown());
    }

    @Test
    void immediateIndicatorShowsAtStartWhenReplyIsLikelySlow() {
        ManualScheduler scheduler = new ManualScheduler();
        RecordingListener listener = new RecordingListener();
        ReplyDelayWatch watch = new ReplyDelayWatch(scheduler);

        watch.start(true, 1500L, 15000L, listener);
        assertEquals(List.of("considering"), listener.events);

        scheduler.advance(15000L);
        assertEquals(List.of("considering", "thinking"), listener.events);

        watch.complete();
        scheduler.advance(5000L);
        assertEquals(List.of("considering", "thinking"), listener.events);
    }

    @Test
    void followupRunsOnceAndCancelPreventsLaterLines() {
        ManualScheduler scheduler = new ManualScheduler();
        RecordingListener listener = new RecordingListener();
        ReplyDelayWatch watch = new ReplyDelayWatch(scheduler);

        watch.start(false, 1500L, 15000L, listener);
        scheduler.advance(15000L);
        assertEquals(List.of("considering", "thinking"), listener.events);

        scheduler.advance(15000L);
        assertEquals(List.of("considering", "thinking"), listener.events);

        watch.cancel();
        scheduler.advance(15000L);
        assertEquals(List.of("considering", "thinking"), listener.events);
        assertTrue(watch.done());
    }

    @Test
    void cancelledWatchDoesNotShowIndicator() {
        ManualScheduler scheduler = new ManualScheduler();
        RecordingListener listener = new RecordingListener();
        ReplyDelayWatch watch = new ReplyDelayWatch(scheduler);

        watch.start(false, 1500L, 0L, listener);
        watch.cancel();
        scheduler.advance(5000L);

        assertTrue(listener.events.isEmpty());
    }

    private static final class RecordingListener implements ReplyDelayWatch.Listener {
        private final List<String> events = new ArrayList<>();

        @Override
        public void showConsidering() {
            events.add("considering");
        }

        @Override
        public void showStillThinking() {
            events.add("thinking");
        }
    }

    private static final class ManualScheduler implements ReplyDelayWatch.Scheduler {
        private final List<Task> tasks = new ArrayList<>();
        private long now;

        @Override
        public ReplyDelayWatch.Handle schedule(long delayMs, Runnable task) {
            Task scheduled = new Task(now + Math.max(0L, delayMs), task);
            tasks.add(scheduled);
            return () -> scheduled.cancelled = true;
        }

        void advance(long deltaMs) {
            now += deltaMs;
            List<Task> due = new ArrayList<>();
            for (Task task : tasks) {
                if (!task.cancelled && !task.ran && task.dueAt <= now) {
                    due.add(task);
                }
            }
            for (Task task : due) {
                task.ran = true;
                task.runnable.run();
            }
        }

        private static final class Task {
            private final long dueAt;
            private final Runnable runnable;
            private boolean cancelled;
            private boolean ran;

            private Task(long dueAt, Runnable runnable) {
                this.dueAt = dueAt;
                this.runnable = runnable;
            }
        }
    }
}
