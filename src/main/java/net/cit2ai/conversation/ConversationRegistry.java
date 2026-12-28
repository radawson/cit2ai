package net.cit2ai.conversation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ConversationRegistry {
    public enum StartResult {
        STARTED,
        ALREADY_ACTIVE,
        NPC_BUSY,
        SWITCHED
    }

    private final Clock clock;
    private final Duration timeout;
    private final Map<UUID, ConversationSession> byPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerByNpc = new ConcurrentHashMap<>();

    public ConversationRegistry(Clock clock, Duration timeout) {
        this.clock = clock;
        this.timeout = timeout;
    }

    public synchronized StartResult start(UUID playerId, UUID npcId) {
        expireStale();
        ConversationSession existing = byPlayer.get(playerId);
        UUID occupant = playerByNpc.get(npcId);
        if (occupant != null && !occupant.equals(playerId)) {
            return StartResult.NPC_BUSY;
        }
        Instant now = clock.instant();
        if (existing != null && existing.npcId().equals(npcId)) {
            existing.touch(now);
            return StartResult.ALREADY_ACTIVE;
        }
        if (existing != null) {
            end(playerId);
        }
        ConversationSession session = new ConversationSession(playerId, npcId, now);
        byPlayer.put(playerId, session);
        playerByNpc.put(npcId, playerId);
        return existing == null ? StartResult.STARTED : StartResult.SWITCHED;
    }

    public synchronized Optional<ConversationSession> session(UUID playerId) {
        expireStale();
        return Optional.ofNullable(byPlayer.get(playerId));
    }

    public synchronized boolean isTalking(UUID playerId) {
        return session(playerId).isPresent();
    }

    public synchronized Optional<UUID> npcFor(UUID playerId) {
        return session(playerId).map(ConversationSession::npcId);
    }

    public synchronized void touch(UUID playerId) {
        ConversationSession session = byPlayer.get(playerId);
        if (session != null) {
            session.touch(clock.instant());
        }
    }

    public synchronized Optional<ConversationSession> end(UUID playerId) {
        ConversationSession session = byPlayer.remove(playerId);
        if (session != null) {
            playerByNpc.remove(session.npcId(), playerId);
        }
        return Optional.ofNullable(session);
    }

    public synchronized List<ConversationSession> expireStale() {
        Instant now = clock.instant();
        List<ConversationSession> expired = new ArrayList<>();
        for (ConversationSession session : List.copyOf(byPlayer.values())) {
            if (session.expired(now, timeout) && !session.generating()) {
                end(session.playerId());
                expired.add(session);
            }
        }
        return expired;
    }

    public synchronized List<ConversationSession> activeSessions() {
        expireStale();
        return List.copyOf(byPlayer.values());
    }

    public Duration timeout() {
        return timeout;
    }
}
