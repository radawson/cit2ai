package net.cit2ai.ollama;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class FallbackLines {
    private final List<String> configured;
    private final Map<UUID, String> lastSuccessful = new ConcurrentHashMap<>();

    public FallbackLines(List<String> configured) {
        this.configured = configured == null || configured.isEmpty()
                ? List.of("Give me a moment, I lost my train of thought.")
                : List.copyOf(configured);
    }

    public void remember(UUID npcId, String line) {
        if (npcId != null && line != null && !line.isBlank()) {
            lastSuccessful.put(npcId, line);
        }
    }

    public String next(UUID npcId) {
        if (npcId != null) {
            String cached = lastSuccessful.get(npcId);
            if (cached != null && !cached.isBlank() && ThreadLocalRandom.current().nextBoolean()) {
                return cached;
            }
        }
        return configured.get(ThreadLocalRandom.current().nextInt(configured.size()));
    }
}
