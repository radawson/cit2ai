package net.cit2ai.avatar;

import java.util.Locale;
import java.util.Optional;

/**
 * Bukkit-free equipment slot names and armor auto-selection from a material
 * name. Runtime code may also consult Paper {@code Material#getEquipmentSlot}.
 */
public final class AvatarEquipSlots {
    public static final String HAND = "hand";
    public static final String OFFHAND = "offhand";
    public static final String HEAD = "head";
    public static final String CHEST = "chest";
    public static final String LEGS = "legs";
    public static final String FEET = "feet";

    private AvatarEquipSlots() {
    }

    public static Optional<String> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (value) {
            case "hand", "mainhand", "main_hand", "weapon" -> Optional.of(HAND);
            case "offhand", "off_hand", "shield" -> Optional.of(OFFHAND);
            case "head", "helmet", "hat", "skull" -> Optional.of(HEAD);
            case "chest", "chestplate", "torso", "elytra" -> Optional.of(CHEST);
            case "legs", "leggings", "pants" -> Optional.of(LEGS);
            case "feet", "boots", "shoes" -> Optional.of(FEET);
            default -> Optional.empty();
        };
    }

    public static boolean isEquipmentSlot(String raw) {
        return parse(raw).isPresent();
    }

    public record EquipArgs(String query, String slot) {
    }

    /**
     * Splits {@code /equip} arguments so multi-word item names stay intact.
     * A trailing equipment slot is optional: {@code diamond sword hand}.
     */
    public static EquipArgs parseEquipArgs(String raw) {
        if (raw == null || raw.isBlank()) {
            return new EquipArgs("", "");
        }
        String text = raw.trim();
        String[] parts = text.split("\\s+");
        if (parts.length >= 2) {
            Optional<String> slot = parse(parts[parts.length - 1]);
            if (slot.isPresent()) {
                StringBuilder query = new StringBuilder();
                for (int i = 0; i < parts.length - 1; i++) {
                    if (i > 0) {
                        query.append(' ');
                    }
                    query.append(parts[i]);
                }
                return new EquipArgs(query.toString(), slot.get());
            }
        }
        return new EquipArgs(text, "");
    }

    public static String autoSlot(String materialName) {
        String name = materialName == null ? "" : materialName.trim().toUpperCase(Locale.ROOT);
        if (name.isEmpty() || name.equals("AIR")) {
            return HAND;
        }
        if (isHead(name)) {
            return HEAD;
        }
        if (isChest(name)) {
            return CHEST;
        }
        if (name.endsWith("_LEGGINGS")) {
            return LEGS;
        }
        if (name.endsWith("_BOOTS")) {
            return FEET;
        }
        if (name.equals("SHIELD")) {
            return OFFHAND;
        }
        return HAND;
    }

    public static String citizensSlot(String slot) {
        String parsed = parse(slot).orElse(HAND);
        return switch (parsed) {
            case OFFHAND -> "OFF_HAND";
            case HEAD -> "HELMET";
            case CHEST -> "CHESTPLATE";
            case LEGS -> "LEGGINGS";
            case FEET -> "BOOTS";
            default -> "HAND";
        };
    }

    private static boolean isHead(String name) {
        return name.endsWith("_HELMET")
                || name.equals("TURTLE_HELMET")
                || name.equals("CARVED_PUMPKIN")
                || name.equals("PLAYER_HEAD")
                || name.equals("PLAYER_WALL_HEAD")
                || name.endsWith("_SKULL")
                || name.endsWith("_HEAD")
                || name.equals("SKELETON_SKULL")
                || name.equals("WITHER_SKELETON_SKULL")
                || name.equals("ZOMBIE_HEAD")
                || name.equals("CREEPER_HEAD")
                || name.equals("PIGLIN_HEAD")
                || name.equals("DRAGON_HEAD");
    }

    private static boolean isChest(String name) {
        return name.endsWith("_CHESTPLATE") || name.equals("ELYTRA");
    }
}
