package net.cit2ai.companion.mind;

import net.cit2ai.memory.CosineSimilarity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Generative-Agents style retrieval: recency, importance, and relevance
 * are min-max normalized, then blended with configurable weights.
 */
public final class MemoryScorer {
    private final double recencyWeight;
    private final double importanceWeight;
    private final double relevanceWeight;
    private final double recencyDecay;

    public MemoryScorer(double recencyWeight, double importanceWeight, double relevanceWeight, double recencyDecay) {
        this.recencyWeight = recencyWeight < 0 ? 0.5 : recencyWeight;
        this.importanceWeight = importanceWeight < 0 ? 1.0 : importanceWeight;
        this.relevanceWeight = relevanceWeight < 0 ? 1.0 : relevanceWeight;
        this.recencyDecay = recencyDecay <= 0 || recencyDecay > 1 ? 0.99 : recencyDecay;
    }

    public double recency(long lastAccessedAt, long now) {
        double hours = Math.max(0.0, (now - lastAccessedAt) / 3_600_000.0);
        return Math.pow(recencyDecay, hours);
    }

    public double pruneScore(Episode episode, long now) {
        if (episode == null) {
            return 0.0;
        }
        return recencyWeight * recency(episode.lastAccessedAt(), now)
                + importanceWeight * (episode.importance() / 10.0);
    }

    public List<Episode> retrieve(List<Episode> memories, float[] query, int topK, long now) {
        if (memories == null || memories.isEmpty() || topK <= 0) {
            return List.of();
        }
        int n = memories.size();
        double[] recency = new double[n];
        double[] importance = new double[n];
        double[] relevance = new double[n];
        for (int i = 0; i < n; i++) {
            Episode episode = memories.get(i);
            recency[i] = recency(episode.lastAccessedAt(), now);
            importance[i] = episode.importance() / 10.0;
            relevance[i] = relevance(query, episode.embedding());
        }
        double[] recencyN = minMax(recency);
        double[] importanceN = minMax(importance);
        double[] relevanceN = minMax(relevance);
        List<Episode> scored = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double score = recencyWeight * recencyN[i]
                    + importanceWeight * importanceN[i]
                    + relevanceWeight * relevanceN[i];
            scored.add(memories.get(i).withScore(score));
        }
        scored.sort(Comparator.comparingDouble(Episode::score).reversed()
                .thenComparing(Comparator.comparingLong(Episode::lastAccessedAt).reversed()));
        if (scored.size() > topK) {
            return List.copyOf(scored.subList(0, topK));
        }
        return List.copyOf(scored);
    }

    public List<Episode> prune(List<Episode> memories, int cap, long now) {
        if (memories == null || memories.isEmpty()) {
            return List.of();
        }
        if (cap <= 0 || memories.size() <= cap) {
            return List.copyOf(memories);
        }
        List<Episode> ranked = new ArrayList<>(memories);
        ranked.sort(Comparator.comparingDouble((Episode episode) -> pruneScore(episode, now)).reversed()
                .thenComparing(Comparator.comparingLong(Episode::lastAccessedAt).reversed()));
        return List.copyOf(ranked.subList(0, cap));
    }

    public Episode findDuplicate(List<Episode> memories, String text, float[] embedding, double threshold) {
        if (memories == null || memories.isEmpty()) {
            return null;
        }
        String normalized = normalize(text);
        Episode best = null;
        double bestScore = threshold;
        for (Episode episode : memories) {
            if (!normalized.isBlank() && normalized.equals(normalize(episode.content()))) {
                return episode;
            }
            double score = relevance(embedding, episode.embedding());
            if (score >= bestScore) {
                bestScore = score;
                best = episode;
            }
        }
        return best;
    }

    static double relevance(float[] query, float[] embedding) {
        if (query == null || embedding == null || query.length == 0 || embedding.length == 0) {
            return 0.0;
        }
        return Math.max(0.0, CosineSimilarity.score(query, embedding));
    }

    static double[] minMax(double[] values) {
        double[] out = new double[values.length];
        if (values.length == 0) {
            return out;
        }
        double min = values[0];
        double max = values[0];
        for (double value : values) {
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        if (max - min < 1.0e-9) {
            for (int i = 0; i < values.length; i++) {
                out[i] = 1.0;
            }
            return out;
        }
        for (int i = 0; i < values.length; i++) {
            out[i] = (values[i] - min) / (max - min);
        }
        return out;
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.trim().toLowerCase().replaceAll("\\s+", " ");
    }
}
