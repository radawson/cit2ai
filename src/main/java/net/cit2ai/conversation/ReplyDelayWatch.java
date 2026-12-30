package net.cit2ai.conversation;

/**
 * Times the considering and still-thinking lines for one in-flight reply.
 * Callbacks never run after {@link #complete()} or {@link #cancel()}.
 */
public final class ReplyDelayWatch {
    public interface Scheduler {
        Handle schedule(long delayMs, Runnable task);
    }

    public interface Handle {
        void cancel();
    }

    public interface Listener {
        void showConsidering();

        void showStillThinking();
    }

    private final Scheduler scheduler;
    private long generation;
    private boolean done = true;
    private boolean consideringShown;
    private boolean followupShown;
    private Handle consideringHandle;
    private Handle followupHandle;

    public ReplyDelayWatch(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    public synchronized void start(boolean immediate, long delayMs, long followupMs, Listener listener) {
        cancelLocked();
        long token = ++generation;
        done = false;
        consideringShown = false;
        followupShown = false;
        long consideringDelay = immediate ? 0L : Math.max(0L, delayMs);
        if (consideringDelay <= 0L) {
            showConsidering(token, listener);
        } else {
            consideringHandle = scheduler.schedule(consideringDelay, () -> showConsidering(token, listener));
        }
        if (followupMs > 0L) {
            long followupDelay = Math.max(followupMs, consideringDelay);
            followupHandle = scheduler.schedule(followupDelay, () -> showFollowup(token, listener));
        }
    }

    public synchronized void complete() {
        done = true;
        generation++;
        cancelHandles();
    }

    public synchronized void cancel() {
        complete();
    }

    public synchronized boolean done() {
        return done;
    }

    public synchronized boolean consideringShown() {
        return consideringShown;
    }

    public synchronized boolean followupShown() {
        return followupShown;
    }

    private void showConsidering(long token, Listener listener) {
        synchronized (this) {
            if (done || token != generation || consideringShown) {
                return;
            }
            consideringShown = true;
        }
        listener.showConsidering();
    }

    private void showFollowup(long token, Listener listener) {
        boolean sendConsidering;
        synchronized (this) {
            if (done || token != generation || followupShown) {
                return;
            }
            sendConsidering = !consideringShown;
            consideringShown = true;
            followupShown = true;
        }
        if (sendConsidering) {
            listener.showConsidering();
        }
        synchronized (this) {
            if (done || token != generation) {
                return;
            }
        }
        listener.showStillThinking();
    }

    private void cancelLocked() {
        done = true;
        generation++;
        cancelHandles();
    }

    private void cancelHandles() {
        if (consideringHandle != null) {
            consideringHandle.cancel();
            consideringHandle = null;
        }
        if (followupHandle != null) {
            followupHandle.cancel();
            followupHandle = null;
        }
    }
}
