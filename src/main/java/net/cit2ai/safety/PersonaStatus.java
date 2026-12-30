package net.cit2ai.safety;

public record PersonaStatus(
        String name,
        String fileName,
        String state,
        String detail
) {
    public String line() {
        return name + " [" + state + "]" + (detail == null || detail.isBlank() ? "" : " " + detail);
    }
}
