package net.cit2ai.ollama;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class GenerationQueue implements AutoCloseable {
    private final int maxActive;
    private final int maxQueued;
    private final Semaphore active;
    private final AtomicInteger queued = new AtomicInteger();
    private final ExecutorService executor;

    public GenerationQueue(int maxActive, int maxQueued) {
        this.maxActive = Math.max(1, maxActive);
        this.maxQueued = Math.max(0, maxQueued);
        this.active = new Semaphore(this.maxActive);
        this.executor = Executors.newFixedThreadPool(this.maxActive, runnable -> {
            Thread thread = new Thread(runnable, "cit2ai-ollama");
            thread.setDaemon(true);
            return thread;
        });
    }

    public boolean isIdle() {
        return active.availablePermits() == maxActive && queued.get() == 0;
    }

    public boolean isBusy() {
        return !isIdle();
    }

    public int queued() {
        return queued.get();
    }

    public <T> CompletableFuture<T> submit(Supplier<CompletableFuture<T>> work) {
        if (queued.get() >= maxQueued && active.availablePermits() == 0) {
            return CompletableFuture.failedFuture(new RejectedExecutionException("generation queue is full"));
        }
        queued.incrementAndGet();
        return CompletableFuture.supplyAsync(() -> {
            try {
                active.acquire();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new RejectedExecutionException("interrupted while waiting for generation slot", ex);
            } finally {
                queued.decrementAndGet();
            }
            try {
                return work.get().join();
            } finally {
                active.release();
            }
        }, executor);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
