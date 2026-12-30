package net.cit2ai.personality;

import net.cit2ai.conversation.DelayMessageSet;

public record Personality(String name, String fileName, String text, DelayMessageSet delayMessages) {
    public Personality {
        name = PersonalityLibrary.normalizeName(name);
        text = text == null ? "" : text.trim();
        delayMessages = delayMessages == null ? DelayMessageSet.empty() : delayMessages;
    }

    public Personality(String name, String fileName, String text) {
        this(name, fileName, text, DelayMessageSet.empty());
    }
}
