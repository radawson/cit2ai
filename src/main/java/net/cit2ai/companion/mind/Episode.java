package net.cit2ai.companion.mind;

import java.util.UUID;

public record Episode(
        long id,
        UUID companionId,
        UUID playerId,
        String content,
        double importance,
        float[] embedding,
        long createdAt,
        long lastAccessedAt,
        double score
) {
    public Episode {
        content = content == null ? "" : content.trim();
        importance = TraitSpec.clamp(importance, 0.0, 10.0);
        embedding = embedding == null ? new float[0] : embedding;
        score = Double.isNaN(score) ? 0.0 : score;
    }

    public Episode withEmbedding(float[] next) {
        return new Episode(id, companionId, playerId, content, importance, next, createdAt, lastAccessedAt, score);
    }

    public Episode withScore(double next) {
        return new Episode(id, companionId, playerId, content, importance, embedding, createdAt, lastAccessedAt, next);
    }

    public Episode accessed(long when) {
        return new Episode(id, companionId, playerId, content, importance, embedding, createdAt, when, score);
    }

    public Episode merged(String nextContent, double nextImportance, float[] nextEmbedding, long when) {
        return new Episode(
                id,
                companionId,
                playerId,
                nextContent,
                Math.max(importance, nextImportance),
                nextEmbedding == null || nextEmbedding.length == 0 ? embedding : nextEmbedding,
                createdAt,
                when,
                score
        );
    }
}
