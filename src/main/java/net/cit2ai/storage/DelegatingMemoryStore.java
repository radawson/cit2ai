package net.cit2ai.storage;

import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.MemoryStore;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Stable MemoryStore handle registered at plugin enable. The real SQL store is
 * attached after background startup finishes.
 */
public final class DelegatingMemoryStore implements MemoryStore {
    private final AtomicReference<MemoryStore> delegate = new AtomicReference<>();

    public void attach(MemoryStore store) {
        delegate.set(store);
    }

    public void detach() {
        delegate.set(null);
    }

    public boolean attached() {
        return delegate.get() != null;
    }

    private MemoryStore require() {
        MemoryStore store = delegate.get();
        if (store == null) {
            throw new IllegalStateException("cit2ai storage is not ready");
        }
        return store;
    }

    @Override
    public void appendTurn(UUID npcId, UUID playerId, String role, String content) {
        require().appendTurn(npcId, playerId, role, content);
    }

    @Override
    public List<ChatTurn> recentTurns(UUID npcId, UUID playerId, int limit) {
        return require().recentTurns(npcId, playerId, limit);
    }

    @Override
    public int turnCount(UUID npcId, UUID playerId) {
        return require().turnCount(npcId, playerId);
    }

    @Override
    public void savePlayerMemory(UUID npcId, UUID playerId, String content, float[] embedding) {
        require().savePlayerMemory(npcId, playerId, content, embedding);
    }

    @Override
    public void saveWorldFact(UUID npcId, String content, float[] embedding) {
        require().saveWorldFact(npcId, content, embedding);
    }

    @Override
    public void saveRelationshipNote(UUID npcId, UUID playerId, String note) {
        require().saveRelationshipNote(npcId, playerId, note);
    }

    @Override
    public Optional<String> relationshipNote(UUID npcId, UUID playerId) {
        return require().relationshipNote(npcId, playerId);
    }

    @Override
    public List<MemoryRecord> listPlayerMemories(UUID npcId, UUID playerId) {
        return require().listPlayerMemories(npcId, playerId);
    }

    @Override
    public List<MemoryRecord> listWorldFacts(UUID npcId) {
        return require().listWorldFacts(npcId);
    }

    @Override
    public List<MemoryRecord> retrieveRelevant(
            UUID npcId,
            UUID playerId,
            float[] queryEmbedding,
            int limit,
            double minScore
    ) {
        return require().retrieveRelevant(npcId, playerId, queryEmbedding, limit, minScore);
    }

    @Override
    public void saveSummary(UUID npcId, UUID playerId, String summary) {
        require().saveSummary(npcId, playerId, summary);
    }

    @Override
    public Optional<String> summary(UUID npcId, UUID playerId) {
        return require().summary(npcId, playerId);
    }

    @Override
    public void pruneTurns(UUID npcId, UUID playerId, int keepRecent) {
        require().pruneTurns(npcId, playerId, keepRecent);
    }

    @Override
    public void clearPlayer(UUID playerId) {
        require().clearPlayer(playerId);
    }

    @Override
    public void clearNpc(UUID npcId) {
        require().clearNpc(npcId);
    }

    @Override
    public void clearPlayerForNpc(UUID npcId, UUID playerId) {
        require().clearPlayerForNpc(npcId, playerId);
    }

    @Override
    public List<ConversationKey> conversationsNeedingSummary(int minTurns) {
        return require().conversationsNeedingSummary(minTurns);
    }

    @Override
    public void close() {
        MemoryStore store = delegate.getAndSet(null);
        if (store != null) {
            store.close();
        }
    }
}
