package net.cit2ai.api;

public record ActionRequest(
        String say,
        ActionType action,
        String target,
        MemoryDraft memory,
        boolean parsedCleanly,
        String raw
) {
    public static ActionRequest fallback(String say, String raw) {
        return new ActionRequest(say, ActionType.NONE, "", MemoryDraft.empty(), false, raw);
    }
}
