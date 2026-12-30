package net.cit2ai.conversation;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public final class ConversationSession {
    private final UUID playerId;
    private final UUID npcId;
    private final Instant startedAt;
    private Instant lastActivityAt;
    private boolean generating;
    private int requestSeq;

    public ConversationSession(UUID playerId, UUID npcId, Instant startedAt) {
        this.playerId = playerId;
        this.npcId = npcId;
        this.startedAt = startedAt;
        this.lastActivityAt = startedAt;
    }

    public UUID playerId() { return playerId; }
    public UUID npcId() { return npcId; }
    public Instant startedAt() { return startedAt; }
    public Instant lastActivityAt() { return lastActivityAt; }
    public boolean generating() { return generating; }
    public int requestSeq() { return requestSeq; }

    public int nextRequest() {
        return ++requestSeq;
    }

    public void touch(Instant now) {
        this.lastActivityAt = now;
    }

    public void setGenerating(boolean generating) {
        this.generating = generating;
    }

    public boolean expired(Instant now, Duration timeout) {
        return Duration.between(lastActivityAt, now).compareTo(timeout) >= 0;
    }
}
