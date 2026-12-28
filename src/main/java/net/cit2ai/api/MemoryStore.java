package net.cit2ai.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistent NPC memory. Player memories stay isolated from shared world facts.
 * Implementations other than SQLite, such as MySQL, can replace this store later.
 */
public interface MemoryStore extends AutoCloseable {
    void appendTurn(UUID npcId, UUID playerId, String role, String content);

    List<ChatTurn> recentTurns(UUID npcId, UUID playerId, int limit);

    int turnCount(UUID npcId, UUID playerId);

    void savePlayerMemory(UUID npcId, UUID playerId, String content, float[] embedding);

    void saveWorldFact(UUID npcId, String content, float[] embedding);

    void saveRelationshipNote(UUID npcId, UUID playerId, String note);

    Optional<String> relationshipNote(UUID npcId, UUID playerId);

    List<MemoryRecord> listPlayerMemories(UUID npcId, UUID playerId);

    List<MemoryRecord> listWorldFacts(UUID npcId);

    List<MemoryRecord> retrieveRelevant(
            UUID npcId,
            UUID playerId,
            float[] queryEmbedding,
            int limit,
            double minScore
    );

    void saveSummary(UUID npcId, UUID playerId, String summary);

    Optional<String> summary(UUID npcId, UUID playerId);

    void pruneTurns(UUID npcId, UUID playerId, int keepRecent);

    void clearPlayer(UUID playerId);

    void clearNpc(UUID npcId);

    void clearPlayerForNpc(UUID npcId, UUID playerId);

    List<ConversationKey> conversationsNeedingSummary(int minTurns);

    @Override
    void close();

    record ConversationKey(UUID npcId, UUID playerId, int turns) {
    }
}
