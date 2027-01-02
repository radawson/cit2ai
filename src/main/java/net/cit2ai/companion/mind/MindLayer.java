package net.cit2ai.companion.mind;

import java.util.List;

/**
 * Evolved companion state layered on top of the personality file. The file
 * itself stays the prompt anchor and is never replaced by these fields.
 */
public record MindLayer(
        String selfDescription,
        String traitLine,
        String relationship,
        List<String> memories,
        CompanionMindSettings settings
) {
    public MindLayer {
        selfDescription = selfDescription == null ? "" : selfDescription.trim();
        traitLine = traitLine == null ? "" : traitLine.trim();
        relationship = relationship == null ? "" : relationship.trim();
        memories = memories == null ? List.of() : List.copyOf(memories);
    }

    public static MindLayer empty() {
        return new MindLayer("", "", "", List.of(), null);
    }

    public boolean blank() {
        return selfDescription.isBlank() && traitLine.isBlank() && relationship.isBlank() && memories.isEmpty();
    }
}
