package net.cit2ai.avatar;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic inventory intents from addressed chat, plus a validator that
 * accepts only the same fixed actions if a later model reply is consulted.
 */
public final class AvatarInventoryIntent {
    public enum Action {
        NONE,
        INVENTORY,
        GIVE,
        TAKE,
        EQUIP,
        UNEQUIP
    }

    public record Intent(Action action, String item, String slot, boolean heldItem) {
        public Intent {
            action = action == null ? Action.NONE : action;
            item = sanitizeArg(item);
            slot = sanitizeArg(slot);
        }

        public static Intent none() {
            return new Intent(Action.NONE, "", "", false);
        }

        public boolean matched() {
            return action != Action.NONE;
        }
    }

    private static final Set<String> ACTIONS = Set.of(
            "none", "inventory", "give", "take", "equip", "unequip"
    );
    private static final Pattern INVENTORY = Pattern.compile(
            "\\b(what are you carrying|what(?:'s| is) in your inventory|show (?:me )?(?:your )?inventory|"
                    + "what do you have|check (?:your )?inventory|your inventory)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TAKE = Pattern.compile(
            "\\b(?:give me back|give back|hand back|hand me back|return (?:the|my|your))\\b"
                    + "(?:\\s+(?:the|my|your))?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TAKE_ALL = Pattern.compile(
            "\\b(?:give me back everything|return everything|take everything back)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern UNEQUIP = Pattern.compile(
            "\\b(?:unequip|take off)\\b(?:\\s+(?:the|your))?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern EQUIP = Pattern.compile(
            "\\b(?:wear|put on|equip|wield)\\b(?:\\s+(?:this|the|your|my))?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern HOLD = Pattern.compile(
            "\\bhold\\s+(?:this|the|your|my)\\b\\s*(.*)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern GIVE = Pattern.compile(
            "\\b(?:take this|have this|please take|i give you)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern LOOKS_LIKE = Pattern.compile(
            "\\b(wear|wield|equip|unequip|carrying|give me back|take this|put on|take off|"
                    + "hold (?:this|the|your|my)|your inventory)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private AvatarInventoryIntent() {
    }

    public static Intent parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isBlank() || looksUnsafe(text)) {
            return Intent.none();
        }
        if (TAKE_ALL.matcher(text).find()) {
            return new Intent(Action.TAKE, "all", "", false);
        }
        if (INVENTORY.matcher(text).find()) {
            return new Intent(Action.INVENTORY, "", "", false);
        }
        Matcher take = TAKE.matcher(text);
        if (take.find()) {
            String item = cleanItem(take.group(1));
            if (item.isBlank()) {
                return Intent.none();
            }
            return new Intent(Action.TAKE, item, "", false);
        }
        Matcher unequip = UNEQUIP.matcher(text);
        if (unequip.find()) {
            String rest = cleanItem(unequip.group(1));
            String slot = slotFromPhrase(rest);
            if (rest.isBlank() && slot.isBlank()) {
                return Intent.none();
            }
            return new Intent(Action.UNEQUIP, rest, slot, rest.isBlank() || rest.equals("this"));
        }
        Matcher equip = EQUIP.matcher(text);
        Matcher hold = HOLD.matcher(text);
        boolean holding = hold.find();
        if (equip.find() || holding) {
            String rest = cleanItem(holding ? hold.group(1) : equip.group(1));
            boolean held = rest.isBlank() || rest.equals("this") || rest.startsWith("this ")
                    || text.toLowerCase(Locale.ROOT).contains(" this");
            String item = rest.replaceFirst("^this\\s*", "").trim();
            String slot = slotFromPhrase(text + " " + rest);
            if (holding || text.toLowerCase(Locale.ROOT).contains("wield")) {
                slot = slot.isBlank() ? AvatarEquipSlots.HAND : slot;
            }
            if (text.toLowerCase(Locale.ROOT).contains("wear") || text.toLowerCase(Locale.ROOT).contains("put on")) {
                if (slot.isBlank()) {
                    slot = slotFromPhrase(item);
                }
            }
            return new Intent(Action.EQUIP, item, slot, held);
        }
        if (GIVE.matcher(text).find()) {
            return new Intent(Action.GIVE, "", "", true);
        }
        return Intent.none();
    }

    public static boolean looksLikeInventoryRequest(String raw) {
        return raw != null && LOOKS_LIKE.matcher(raw).find() && !looksUnsafe(raw);
    }

    public static Optional<Intent> parseModel(String raw) {
        if (raw == null || raw.isBlank() || looksUnsafe(raw)) {
            return Optional.empty();
        }
        String trimmed = stripFence(raw.trim());
        try {
            JsonElement element = JsonParser.parseString(trimmed);
            if (!element.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject object = element.getAsJsonObject();
            String actionRaw = stringField(object, "action").toLowerCase(Locale.ROOT);
            if (!ACTIONS.contains(actionRaw)) {
                return Optional.empty();
            }
            Action action = Action.valueOf(actionRaw.toUpperCase(Locale.ROOT));
            String item = sanitizeArg(stringField(object, "item"));
            String slot = sanitizeArg(stringField(object, "slot"));
            if (!slot.isBlank() && AvatarEquipSlots.parse(slot).isEmpty() && !slot.matches("\\d{1,2}")) {
                return Optional.empty();
            }
            boolean held = item.isBlank() || item.equals("this");
            if (action == Action.NONE) {
                return Optional.of(Intent.none());
            }
            return Optional.of(new Intent(action, item, slot, held && action != Action.INVENTORY));
        } catch (JsonSyntaxException | IllegalArgumentException | UnsupportedOperationException | IllegalStateException ex) {
            return Optional.empty();
        }
    }

    public static String modelPrompt(String playerMessage) {
        return """
                Choose one inventory action for the Minecraft avatar. Reply with JSON only.
                Allowed actions: none, inventory, give, take, equip, unequip.
                Fields: action, item, slot.
                slot must be empty or one of: hand, offhand, head, chest, legs, feet, or a storage slot number 0-35.
                Never invent other actions or commands.
                Player message: %s
                """.formatted(playerMessage == null ? "" : playerMessage);
    }

    static boolean looksUnsafe(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("/")
                || lower.contains("op ")
                || lower.contains("luckperms")
                || lower.contains("console");
    }

    private static String slotFromPhrase(String phrase) {
        if (phrase == null || phrase.isBlank()) {
            return "";
        }
        String lower = phrase.toLowerCase(Locale.ROOT);
        for (String token : lower.split("[^a-z0-9_]+")) {
            Optional<String> slot = AvatarEquipSlots.parse(token);
            if (slot.isPresent()) {
                return slot.get();
            }
            String auto = AvatarEquipSlots.autoSlot(token.replace(' ', '_'));
            if (!auto.equals(AvatarEquipSlots.HAND) && token.length() > 3) {
                return auto;
            }
            if (token.endsWith("helmet") || token.equals("helmet")) {
                return AvatarEquipSlots.HEAD;
            }
            if (token.endsWith("chestplate") || token.equals("chestplate") || token.equals("elytra")) {
                return AvatarEquipSlots.CHEST;
            }
            if (token.endsWith("leggings") || token.equals("leggings")) {
                return AvatarEquipSlots.LEGS;
            }
            if (token.endsWith("boots") || token.equals("boots")) {
                return AvatarEquipSlots.FEET;
            }
            if (token.equals("shield")) {
                return AvatarEquipSlots.OFFHAND;
            }
        }
        return "";
    }

    private static String cleanItem(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim().replaceAll("[.!?]+$", "").trim();
        text = text.replace(',', ' ').replace(';', ' ').replace(':', ' ');
        text = text.replaceAll("\\s+", " ").trim();
        text = text.replaceFirst("(?i)\\s+please$", "").trim();
        text = text.replaceFirst("^(the|your|my|this)\\s+", "");
        return sanitizeArg(text);
    }

    private static String sanitizeArg(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        if (text.length() > 64) {
            text = text.substring(0, 64);
        }
        if (!text.matches("[a-z0-9 _\\-]*")) {
            return "";
        }
        return text;
    }

    private static String stringField(JsonObject object, String key) {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            return "";
        }
        JsonElement value = object.get(key);
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Inventory model field must be a string");
        }
        return value.getAsString();
    }

    private static String stripFence(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstNl = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNl > 0 && lastFence > firstNl) {
                return text.substring(firstNl + 1, lastFence).trim();
            }
        }
        return text;
    }
}
