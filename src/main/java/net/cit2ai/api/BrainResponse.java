package net.cit2ai.api;

public record BrainResponse(
        String say,
        ActionType action,
        String target,
        MemoryDraft memory,
        boolean fallback,
        String fallbackReason
) {
    public static BrainResponse spoken(String say, ActionType action, String target, MemoryDraft memory) {
        return new BrainResponse(say, action, target, memory, false, "");
    }

    public static BrainResponse fallback(String say, String reason) {
        return new BrainResponse(say, ActionType.NONE, "", MemoryDraft.empty(), true, reason);
    }
}
