package net.cit2ai.api;

import java.util.List;
import java.util.UUID;

public record BrainRequest(
        UUID npcId,
        UUID playerId,
        String playerName,
        String npcName,
        String playerMessage,
        String systemPrompt,
        List<ChatTurn> history,
        List<MemoryRecord> memories,
        String relationshipNote
) {
}
