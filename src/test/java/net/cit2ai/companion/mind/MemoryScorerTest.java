package net.cit2ai.companion.mind;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryScorerTest {
    @Test
    void retrievalPrefersRelevantImportantRecentMemories() {
        MemoryScorer scorer = new MemoryScorer(0.5, 1.0, 1.0, 0.99);
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        long now = 1_700_000_000_000L;
        Episode close = episode(1, companion, player, "likes river stones", 8, new float[] {1f, 0f}, now);
        Episode far = episode(2, companion, player, "owns a boat", 3, new float[] {0f, 1f}, now - 86_400_000L);
        List<Episode> top = scorer.retrieve(List.of(close, far), new float[] {0.9f, 0.1f}, 1, now);
        assertEquals(1, top.size());
        assertEquals("likes river stones", top.getFirst().content());
        assertTrue(top.getFirst().score() > 0);
    }

    @Test
    void pruningKeepsTheHighestCombinedScore() {
        MemoryScorer scorer = new MemoryScorer(0.5, 1.0, 1.0, 0.99);
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        long now = 1_700_000_000_000L;
        List<Episode> kept = scorer.prune(List.of(
                episode(1, companion, player, "old low", 1, new float[] {1f, 0f}, now - 200_000_000L),
                episode(2, companion, player, "fresh high", 9, new float[] {1f, 0f}, now),
                episode(3, companion, player, "mid", 5, new float[] {1f, 0f}, now - 3_600_000L)
        ), 2, now);
        assertEquals(2, kept.size());
        assertTrue(kept.stream().anyMatch(episode -> episode.content().equals("fresh high")));
        assertTrue(kept.stream().noneMatch(episode -> episode.content().equals("old low")));
    }

    @Test
    void duplicateDetectionMatchesTextOrEmbedding() {
        MemoryScorer scorer = new MemoryScorer(0.5, 1.0, 1.0, 0.99);
        UUID companion = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        Episode existing = episode(1, companion, player, "Likes river stones", 6, new float[] {1f, 0f}, 1L);
        assertEquals(existing, scorer.findDuplicate(List.of(existing), "likes river stones", new float[] {0f, 1f}, 0.92));
        assertEquals(existing, scorer.findDuplicate(List.of(existing), "collects pebbles", new float[] {0.99f, 0.01f}, 0.92));
    }

    private static Episode episode(
            long id,
            UUID companion,
            UUID player,
            String content,
            double importance,
            float[] embedding,
            long when
    ) {
        return new Episode(id, companion, player, content, importance, embedding, when, when, 0.0);
    }
}
