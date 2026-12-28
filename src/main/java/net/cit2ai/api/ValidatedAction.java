package net.cit2ai.api;

public record ValidatedAction(
        String say,
        ActionType action,
        String target,
        MemoryDraft memory,
        boolean accepted,
        String rejectionReason
) {
    public static ValidatedAction accept(String say, ActionType action, String target, MemoryDraft memory) {
        return new ValidatedAction(say, action, target, memory, true, "");
    }

    public static ValidatedAction rejectToSpeech(String say, MemoryDraft memory, String reason) {
        return new ValidatedAction(say, ActionType.NONE, "", memory, false, reason);
    }
}
