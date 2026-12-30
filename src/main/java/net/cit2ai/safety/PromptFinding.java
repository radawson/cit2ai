package net.cit2ai.safety;

public record PromptFinding(
        String file,
        int line,
        String ruleId,
        PromptAction action,
        String excerpt
) {
    public PromptFinding {
        file = file == null ? "" : file;
        ruleId = ruleId == null ? "" : ruleId;
        action = action == null ? PromptAction.WARN : action;
        excerpt = excerpt == null ? "" : excerpt;
        if (line < 1) {
            line = 1;
        }
    }

    public String describe() {
        String where = file.isBlank() ? "line " + line : file + ":" + line;
        return where + " rule=" + ruleId + " action=" + action.wireName()
                + (excerpt.isBlank() ? "" : " match=\"" + excerpt + "\"");
    }
}
