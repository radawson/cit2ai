package net.cit2ai.ollama;

import net.cit2ai.action.ActionParser;
import net.cit2ai.api.ActionRequest;
import net.cit2ai.api.AiBrainProvider;
import net.cit2ai.api.BrainRequest;
import net.cit2ai.api.BrainResponse;
import net.cit2ai.api.MemoryDraft;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.safety.PromptGuard;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class OllamaBrainProvider implements AiBrainProvider, AutoCloseable {
    private final PluginSettings settings;
    private final OllamaClient client;
    private final GenerationQueue queue;
    private final FallbackLines fallbackLines;
    private final Map<UUID, Long> lastPlayerRequest = new ConcurrentHashMap<>();
    private final AtomicBoolean reachable = new AtomicBoolean(false);
    private final ModelLoadMonitor modelLoad;
    private final AtomicBoolean warming = new AtomicBoolean(false);
    private volatile PromptGuard promptGuard = PromptGuard.defaults();

    public OllamaBrainProvider(PluginSettings settings) {
        this(settings, new OllamaClient(settings), new GenerationQueue(
                settings.maxActiveGenerations(),
                settings.maxQueuedGenerations()
        ), new FallbackLines(settings.fallbackLines()));
    }

    public OllamaBrainProvider(
            PluginSettings settings,
            OllamaClient client,
            GenerationQueue queue,
            FallbackLines fallbackLines
    ) {
        this.settings = settings;
        this.client = client;
        this.queue = queue;
        this.fallbackLines = fallbackLines;
        this.modelLoad = new ModelLoadMonitor(client, settings.delayFeedback().modelStatusCacheMs());
        refreshReachable();
        modelLoad.refreshAsync();
    }

    public void setPromptGuard(PromptGuard promptGuard) {
        this.promptGuard = promptGuard == null ? PromptGuard.defaults() : promptGuard;
    }

    public GenerationQueue queue() {
        return queue;
    }

    public OllamaClient client() {
        return client;
    }

    public void refreshReachable() {
        client.ping().thenAccept(reachable::set);
        modelLoad.refreshIfStale();
    }

    public ModelLoadMonitor modelLoad() {
        return modelLoad;
    }

    public boolean chatModelKnownCold() {
        return modelLoad.knownCold();
    }

    public boolean likelySlowReply() {
        return queue.isBusy() || modelLoad.knownCold();
    }

    public void warmupChatModel() {
        if (!warming.compareAndSet(false, true)) {
            return;
        }
        if (modelLoad.knownLoaded()) {
            warming.set(false);
            return;
        }
        queue.submit(() -> client.warmupChatModel().thenApply(ignored -> {
            modelLoad.markLoaded();
            reachable.set(true);
            return Boolean.TRUE;
        })).whenComplete((ignored, error) -> {
            warming.set(false);
            if (error != null) {
                reachable.set(false);
            } else {
                modelLoad.refreshAsync();
            }
        });
    }

    @Override
    public CompletableFuture<BrainResponse> complete(BrainRequest request) {
        long now = System.currentTimeMillis();
        Long last = lastPlayerRequest.get(request.playerId());
        if (last != null && now - last < settings.playerCooldownMs()) {
            return CompletableFuture.completedFuture(
                    BrainResponse.fallback(
                            promptGuard.sanitizePlayerFacing(fallbackLines.next(request.npcId()), "fallback"),
                            "cooldown"
                    )
            );
        }
        lastPlayerRequest.put(request.playerId(), now);

        return queue.submit(() -> client.chat(PromptBuilder.build(request, settings, promptGuard))
                .thenApply(raw -> {
                    ActionRequest parsed = ActionParser.parse(raw);
                    String say = promptGuard.filterOutput(parsed.say());
                    MemoryDraft memory = filterMemory(parsed.memory());
                    fallbackLines.remember(request.npcId(), say);
                    reachable.set(true);
                    modelLoad.markLoaded();
                    return BrainResponse.spoken(say, parsed.action(), parsed.target(), memory);
                }))
                .exceptionally(ex -> {
                    reachable.set(false);
                    return BrainResponse.fallback(
                            promptGuard.sanitizePlayerFacing(fallbackLines.next(request.npcId()), "fallback"),
                            rootMessage(ex)
                    );
                });
    }

    @Override
    public CompletableFuture<float[]> embed(String text) {
        return client.embed(text).exceptionally(ex -> new float[0]);
    }

    @Override
    public boolean isBusy() {
        return queue.isBusy();
    }

    @Override
    public boolean isReachable() {
        return reachable.get();
    }

    @Override
    public int queuedGenerations() {
        return queue.queued();
    }

    @Override
    public String chatModel() {
        return settings.chatModel();
    }

    @Override
    public String embeddingModel() {
        return settings.embeddingModel();
    }

    @Override
    public void rememberFallback(UUID npcId, String line) {
        fallbackLines.remember(npcId, line);
    }

    public boolean queueIdle() {
        return queue.isIdle();
    }

    @Override
    public void close() {
        queue.close();
    }

    private MemoryDraft filterMemory(MemoryDraft memory) {
        if (memory == null) {
            return MemoryDraft.empty();
        }
        return new MemoryDraft(
                safeMemory(memory.playerNote()),
                safeMemory(memory.worldFact())
        );
    }

    private String safeMemory(String note) {
        if (note == null || note.isBlank()) {
            return "";
        }
        String filtered = promptGuard.filterOutput(note);
        if (filtered.equals(promptGuard.settings().outputSafeLine())) {
            return "";
        }
        return filtered;
    }

    private static String rootMessage(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
