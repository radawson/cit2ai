package net.cit2ai.personality;

public record Personality(String name, String fileName, String text) {
    public Personality {
        name = PersonalityLibrary.normalizeName(name);
        text = text == null ? "" : text.trim();
    }
}
