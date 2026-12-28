package net.cit2ai.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Shared language-model client other plugins can reuse through Bukkit's ServicesManager.
 */
public interface AiBrainProvider {
    CompletableFuture<BrainResponse> complete(BrainRequest request);

    CompletableFuture<float[]> embed(String text);

    boolean isBusy();

    boolean isReachable();

    int queuedGenerations();

    String chatModel();

    String embeddingModel();

    void rememberFallback(UUID npcId, String line);
}
