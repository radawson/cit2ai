package net.cit2ai.api;

import java.time.Instant;
import java.util.UUID;

public record MemoryRecord(
        long id,
        UUID npcId,
        UUID playerId,
        MemoryScope scope,
        String content,
        float[] embedding,
        Instant createdAt,
        double score
) {
    public MemoryRecord withScore(double newScore) {
        return new MemoryRecord(id, npcId, playerId, scope, content, embedding, createdAt, newScore);
    }
}
