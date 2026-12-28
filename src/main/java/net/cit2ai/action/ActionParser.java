package net.cit2ai.action;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import net.cit2ai.api.ActionRequest;
import net.cit2ai.api.ActionType;
import net.cit2ai.api.MemoryDraft;

public final class ActionParser {
    private ActionParser() {
    }

    public static ActionRequest parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return ActionRequest.fallback("...", "");
        }
        String trimmed = stripCodeFence(raw.trim());
        try {
            JsonElement element = JsonParser.parseString(trimmed);
            if (!element.isJsonObject()) {
                return ActionRequest.fallback(trimmed, raw);
            }
            JsonObject object = element.getAsJsonObject();
            String say = stringField(object, "say");
            if (say.isBlank()) {
                say = "...";
            }
            String actionRaw = stringField(object, "action");
            ActionType action = ActionType.fromWire(actionRaw).orElse(ActionType.NONE);
            String target = stringField(object, "target");
            MemoryDraft memory = parseMemory(object.get("memory"));
            boolean knownAction = actionRaw.isBlank() || ActionType.fromWire(actionRaw).isPresent();
            return new ActionRequest(say, knownAction ? action : ActionType.NONE, target, memory, knownAction, raw);
        } catch (JsonSyntaxException ex) {
            return ActionRequest.fallback(trimmed, raw);
        }
    }

    public static String schemaJson() {
        return """
                {
                  "type": "object",
                  "properties": {
                    "say": { "type": "string" },
                    "action": {
                      "type": "string",
                      "enum": ["none", "look_at_player", "walk_to", "follow", "emote", "give_info"]
                    },
                    "target": { "type": "string" },
                    "memory": {
                      "type": "object",
                      "properties": {
                        "player_note": { "type": "string" },
                        "world_fact": { "type": "string" }
                      },
                      "required": ["player_note", "world_fact"]
                    }
                  },
                  "required": ["say", "action", "target", "memory"]
                }
                """;
    }

    private static MemoryDraft parseMemory(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return MemoryDraft.empty();
        }
        if (element.isJsonPrimitive()) {
            return new MemoryDraft(element.getAsString(), "");
        }
        if (!element.isJsonObject()) {
            return MemoryDraft.empty();
        }
        JsonObject memory = element.getAsJsonObject();
        return new MemoryDraft(stringField(memory, "player_note"), stringField(memory, "world_fact"));
    }

    private static String stringField(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            return element.getAsString().trim();
        }
        return "";
    }

    static String stripCodeFence(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0) {
                text = text.substring(firstNewline + 1);
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
        }
        return text.trim();
    }
}
