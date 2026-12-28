package net.cit2ai.api;

import java.time.Instant;
import java.util.UUID;

public record ChatTurn(
        long id,
        UUID npcId,
        UUID playerId,
        String role,
        String content,
        Instant createdAt
) {
}
