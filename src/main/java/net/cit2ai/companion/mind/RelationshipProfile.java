package net.cit2ai.companion.mind;

import java.util.UUID;

public record RelationshipProfile(
        UUID companionId,
        UUID playerId,
        String summary,
        String tone,
        double trust,
        double affinity,
        long updatedAt
) {
    public RelationshipProfile {
        summary = summary == null ? "" : summary.trim();
        tone = tone == null ? "" : tone.trim();
        trust = TraitSpec.clamp(trust, 0.0, 1.0);
        affinity = TraitSpec.clamp(affinity, 0.0, 1.0);
    }

    public static RelationshipProfile empty(UUID companionId, UUID playerId) {
        return new RelationshipProfile(companionId, playerId, "", "", 0.5, 0.5, 0L);
    }

    public boolean blank() {
        return updatedAt == 0L && summary.isBlank() && tone.isBlank();
    }

    public String promptText() {
        if (blank()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        if (!summary.isBlank()) {
            out.append(summary);
        }
        if (!tone.isBlank()) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append("Tone: ").append(tone).append('.');
        }
        out.append(" Trust ").append(String.format(java.util.Locale.ROOT, "%.2f", trust));
        out.append(", affinity ").append(String.format(java.util.Locale.ROOT, "%.2f", affinity)).append('.');
        return out.toString();
    }
}
