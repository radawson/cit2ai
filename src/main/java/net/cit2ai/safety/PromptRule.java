package net.cit2ai.safety;

import java.util.regex.Pattern;

public record PromptRule(
        String id,
        String category,
        Pattern pattern,
        PromptAction action,
        boolean builtIn
) {
    public PromptRule {
        id = id == null ? "unnamed" : id;
        category = category == null ? "custom" : category;
        action = action == null ? PromptAction.BLOCK : action;
    }
}
