package net.cit2ai.companion.mind;

import java.util.UUID;

public record MindJob(
        long id,
        UUID companionId,
        UUID playerId,
        String kind,
        String payload,
        int attempts,
        long nextAttemptAt,
        long createdAt
) {
    public static final String EXTRACT = "extract";
    public static final String EMBED = "embed";
    public static final String REFLECT = "reflect";

    public MindJob {
        kind = kind == null ? "" : kind.trim().toLowerCase();
        payload = payload == null ? "" : payload;
        attempts = Math.max(0, attempts);
    }
}
