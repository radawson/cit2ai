package net.cit2ai.api;

public record MemoryDraft(String playerNote, String worldFact) {
    public static MemoryDraft empty() {
        return new MemoryDraft("", "");
    }

    public boolean hasPlayerNote() {
        return playerNote != null && !playerNote.isBlank();
    }

    public boolean hasWorldFact() {
        return worldFact != null && !worldFact.isBlank();
    }
}
