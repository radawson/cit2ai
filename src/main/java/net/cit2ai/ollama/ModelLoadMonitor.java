package net.cit2ai.ollama;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Caches whether the chat model is loaded in Ollama so conversation start can
 * decide on an immediate delay indicator without waiting on HTTP.
 */
public final class ModelLoadMonitor {
    public enum Status {
        UNKNOWN,
        LOADED,
        COLD
    }

    private final OllamaClient client;
    private final long cacheMs;
    private final AtomicReference<Status> status = new AtomicReference<>(Status.UNKNOWN);
    private final AtomicLong checkedAt = new AtomicLong(0L);
    private final AtomicBoolean refreshing = new AtomicBoolean(false);

    public ModelLoadMonitor(OllamaClient client, long cacheMs) {
        this.client = client;
        this.cacheMs = Math.max(250L, cacheMs);
    }

    public Status status() {
        long age = System.currentTimeMillis() - checkedAt.get();
        if (checkedAt.get() == 0L || age > cacheMs) {
            refreshAsync();
            if (age > cacheMs * 4) {
                return Status.UNKNOWN;
            }
        }
        return status.get();
    }

    public boolean knownCold() {
        return status() == Status.COLD;
    }

    public boolean knownLoaded() {
        Status current = status.get();
        long age = System.currentTimeMillis() - checkedAt.get();
        return current == Status.LOADED && checkedAt.get() != 0L && age <= cacheMs * 4;
    }

    public void markLoaded() {
        status.set(Status.LOADED);
        checkedAt.set(System.currentTimeMillis());
    }

    public void refreshAsync() {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        client.chatModelLoaded()
                .whenComplete((loaded, error) -> {
                    refreshing.set(false);
                    if (error != null || loaded == null) {
                        return;
                    }
                    status.set(loaded ? Status.LOADED : Status.COLD);
                    checkedAt.set(System.currentTimeMillis());
                });
    }

    public void refreshIfStale() {
        long age = System.currentTimeMillis() - checkedAt.get();
        if (checkedAt.get() == 0L || age > cacheMs) {
            refreshAsync();
        }
    }
}
