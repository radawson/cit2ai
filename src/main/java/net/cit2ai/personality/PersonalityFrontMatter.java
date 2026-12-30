package net.cit2ai.personality;

import net.cit2ai.conversation.DelayMessageSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Optional YAML front matter at the top of a personality file. The body after
 * the closing fence is the personality text sent to the model.
 */
public final class PersonalityFrontMatter {
    public record Parsed(String body, DelayMessageSet delayMessages) {
        public Parsed {
            body = body == null ? "" : body;
            delayMessages = delayMessages == null ? DelayMessageSet.empty() : delayMessages;
        }
    }

    private PersonalityFrontMatter() {
    }

    public static Parsed parse(String raw) {
        if (raw == null) {
            return new Parsed("", DelayMessageSet.empty());
        }
        String text = raw.replace("\r\n", "\n");
        if (!text.startsWith("---\n") && !text.equals("---")) {
            return new Parsed(text.trim(), DelayMessageSet.empty());
        }
        int close = text.indexOf("\n---", 3);
        if (close < 0) {
            return new Parsed(text.trim(), DelayMessageSet.empty());
        }
        String yaml = close <= 4 ? "" : text.substring(4, close);
        int bodyStart = Math.min(text.length(), close + 4);
        String body = text.substring(bodyStart);
        if (body.startsWith("\n")) {
            body = body.substring(1);
        }
        return new Parsed(body.trim(), readDelayMessages(yaml));
    }

    static DelayMessageSet readDelayMessages(String yaml) {
        List<String> considering = new ArrayList<>();
        List<String> thinking = new ArrayList<>();
        List<String> fallback = new ArrayList<>();
        boolean inDelay = false;
        DelayMessageSet.Kind current = null;
        for (String rawLine : yaml.split("\n", -1)) {
            String line = stripComment(rawLine);
            if (line.isBlank()) {
                continue;
            }
            int indent = indentOf(rawLine);
            String trimmed = line.trim();
            if (indent == 0) {
                inDelay = trimmed.equals("delay-messages:") || trimmed.equals("delay_messages:");
                current = null;
                continue;
            }
            if (!inDelay) {
                continue;
            }
            if (trimmed.endsWith(":") && !trimmed.startsWith("-")) {
                current = kindFromKey(trimmed.substring(0, trimmed.length() - 1).trim());
                continue;
            }
            if (trimmed.startsWith("-") && current != null) {
                String value = unquote(trimmed.substring(1).trim());
                if (!value.isBlank()) {
                    listFor(current, considering, thinking, fallback).add(value);
                }
            }
        }
        return new DelayMessageSet(considering, thinking, fallback);
    }

    private static DelayMessageSet.Kind kindFromKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT).replace('_', '-');
        if (DelayMessageSet.Kind.THINKING.matches(normalized) || normalized.equals("still-thinking")) {
            return DelayMessageSet.Kind.THINKING;
        }
        if (DelayMessageSet.Kind.FALLBACK.matches(normalized)) {
            return DelayMessageSet.Kind.FALLBACK;
        }
        if (DelayMessageSet.Kind.CONSIDERING.matches(normalized) || normalized.equals("considering")) {
            return DelayMessageSet.Kind.CONSIDERING;
        }
        return null;
    }

    private static List<String> listFor(
            DelayMessageSet.Kind kind,
            List<String> considering,
            List<String> thinking,
            List<String> fallback
    ) {
        return switch (kind) {
            case CONSIDERING -> considering;
            case THINKING -> thinking;
            case FALLBACK -> fallback;
        };
    }

    private static String stripComment(String line) {
        boolean quoted = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if ((ch == '"' || ch == '\'') && (i == 0 || line.charAt(i - 1) != '\\')) {
                if (!quoted) {
                    quoted = true;
                    quote = ch;
                } else if (quote == ch) {
                    quoted = false;
                }
            } else if (ch == '#' && !quoted) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int indentOf(String line) {
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') {
            indent++;
        }
        return indent;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }
}
