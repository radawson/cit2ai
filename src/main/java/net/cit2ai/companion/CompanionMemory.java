package net.cit2ai.companion;

import net.cit2ai.api.ChatTurn;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Short in-memory conversation history for one companion and one speaker.
 */
public final class CompanionMemory {
    private final int maxTurns;
    private final List<ChatTurn> turns = new ArrayList<>();
    private long nextId = 1L;

    public CompanionMemory(int maxTurns) {
        this.maxTurns = Math.max(2, maxTurns);
    }

    public synchronized void append(UUID npcId, UUID playerId, String role, String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        turns.add(new ChatTurn(nextId++, npcId, playerId, role, content.trim(), Instant.now()));
        while (turns.size() > maxTurns) {
            turns.removeFirst();
        }
    }

    public synchronized List<ChatTurn> recent() {
        return List.copyOf(turns);
    }

    public synchronized void replace(List<ChatTurn> loaded) {
        turns.clear();
        nextId = 1L;
        if (loaded == null) {
            return;
        }
        for (ChatTurn turn : loaded) {
            if (turn == null || turn.content() == null || turn.content().isBlank()) {
                continue;
            }
            turns.add(turn);
            nextId = Math.max(nextId, turn.id() + 1);
        }
        while (turns.size() > maxTurns) {
            turns.removeFirst();
        }
    }

    public synchronized void clear() {
        turns.clear();
    }

    public synchronized int size() {
        return turns.size();
    }
}
