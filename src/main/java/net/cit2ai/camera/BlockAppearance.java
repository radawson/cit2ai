package net.cit2ai.camera;

import java.util.Locale;
import java.util.Map;

public final class BlockAppearance {
    private static final Map<String, Integer> COLORS = Map.ofEntries(
            Map.entry("GRASS_BLOCK", 0xFF5D9C3D),
            Map.entry("DIRT", 0xFF8A5A32),
            Map.entry("COARSE_DIRT", 0xFF7A4E2C),
            Map.entry("PODZOL", 0xFF6B4423),
            Map.entry("STONE", 0xFF7A7A7A),
            Map.entry("COBBLESTONE", 0xFF6E6E6E),
            Map.entry("MOSSY_COBBLESTONE", 0xFF5F7358),
            Map.entry("ANDESITE", 0xFF8A8A8A),
            Map.entry("DIORITE", 0xFFC8C8C8),
            Map.entry("GRANITE", 0xFF9A6A58),
            Map.entry("DEEPSLATE", 0xFF4A4A4E),
            Map.entry("SAND", 0xFFD8C48A),
            Map.entry("RED_SAND", 0xFFB85A2A),
            Map.entry("SANDSTONE", 0xFFD2C08A),
            Map.entry("GRAVEL", 0xFF8A8078),
            Map.entry("OAK_LOG", 0xFF6B4F2A),
            Map.entry("OAK_PLANKS", 0xFFB8945A),
            Map.entry("OAK_LEAVES", 0xFF3F7A2A),
            Map.entry("BIRCH_LOG", 0xFFD8D0B8),
            Map.entry("BIRCH_LEAVES", 0xFF6A9A3A),
            Map.entry("SPRUCE_LOG", 0xFF4A3420),
            Map.entry("SPRUCE_LEAVES", 0xFF2F5A32),
            Map.entry("WATER", 0xFF2F6FBF),
            Map.entry("LAVA", 0xFFE06010),
            Map.entry("GLASS", 0xFFC8E4F0),
            Map.entry("ICE", 0xFF9ED4F0),
            Map.entry("SNOW_BLOCK", 0xFFF2F6FA),
            Map.entry("SNOW", 0xFFF2F6FA),
            Map.entry("CLAY", 0xFF9AA3B0),
            Map.entry("TERRACOTTA", 0xFF9A5A3A),
            Map.entry("NETHERRACK", 0xFF6A2A2A),
            Map.entry("END_STONE", 0xFFD8D89A),
            Map.entry("OBSIDIAN", 0xFF1A1028),
            Map.entry("BEDROCK", 0xFF333333),
            Map.entry("COAL_ORE", 0xFF5A5A5A),
            Map.entry("IRON_ORE", 0xFF8A7A6A),
            Map.entry("GOLD_ORE", 0xFF8A7A40),
            Map.entry("BRICKS", 0xFF9A4A3A),
            Map.entry("STONE_BRICKS", 0xFF7A7A72),
            Map.entry("BOOKSHELF", 0xFF8A6A3A),
            Map.entry("WHITE_WOOL", 0xFFE8E8E8),
            Map.entry("SHORT_GRASS", 0xFF4F8A32),
            Map.entry("TALL_GRASS", 0xFF4F8A32),
            Map.entry("FERN", 0xFF3F7A32)
    );

    private BlockAppearance() {
    }

    public static String normalize(String material) {
        if (material == null || material.isBlank()) {
            return "AIR";
        }
        String name = material.trim().toUpperCase(Locale.ROOT);
        int colon = name.indexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        return name;
    }

    public static boolean isAir(String material) {
        String name = normalize(material);
        return name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR") || name.equals("UNLOADED");
    }

    public static boolean isLiquid(String material) {
        String name = normalize(material);
        return name.equals("WATER") || name.equals("LAVA") || name.equals("BUBBLE_COLUMN");
    }

    public static boolean isTranslucent(String material) {
        String name = normalize(material);
        if (isAir(name) || isLiquid(name)) {
            return true;
        }
        return name.contains("GLASS")
                || name.contains("LEAVES")
                || name.equals("ICE")
                || name.equals("FROSTED_ICE")
                || name.contains("STAINED_GLASS")
                || name.equals("IRON_BARS")
                || name.equals("LADDER")
                || name.equals("VINE")
                || name.equals("SHORT_GRASS")
                || name.equals("TALL_GRASS")
                || name.equals("FERN")
                || name.equals("SNOW")
                || name.contains("CARPET")
                || name.contains("SLAB")
                || name.contains("FENCE")
                || name.contains("PANE");
    }

    public static int argb(String material) {
        String name = normalize(material);
        Integer known = COLORS.get(name);
        if (known != null) {
            return known;
        }
        if (name.contains("LEAVES")) {
            return 0xFF3F7A2A;
        }
        if (name.contains("LOG") || name.contains("WOOD") || name.contains("PLANKS")) {
            return 0xFF8A6232;
        }
        if (name.contains("WOOL") || name.contains("CONCRETE") || name.contains("TERRACOTTA")) {
            return dyeColor(name);
        }
        if (name.contains("ORE")) {
            return 0xFF7A7268;
        }
        if (name.contains("GLASS")) {
            return 0xFFC8E4F0;
        }
        int hash = name.hashCode();
        int r = 80 + Math.floorMod(hash, 100);
        int g = 80 + Math.floorMod(hash >> 8, 100);
        int b = 80 + Math.floorMod(hash >> 16, 100);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static int alpha(String material) {
        String name = normalize(material);
        if (isAir(name)) {
            return 0;
        }
        if (name.equals("WATER") || name.equals("BUBBLE_COLUMN")) {
            return 110;
        }
        if (name.equals("LAVA")) {
            return 200;
        }
        if (name.contains("GLASS") || name.equals("ICE") || name.equals("FROSTED_ICE")) {
            return 90;
        }
        if (name.contains("LEAVES") || name.equals("VINE")) {
            return 180;
        }
        if (isTranslucent(name)) {
            return 200;
        }
        return 255;
    }

    public static String textureName(String material, int faceNy) {
        String name = normalize(material).toLowerCase(Locale.ROOT);
        if (name.equals("grass_block")) {
            return faceNy > 0 ? "grass_block_top" : "grass_block_side";
        }
        if (name.equals("water") || name.equals("bubble_column")) {
            return "water_still";
        }
        if (name.equals("lava")) {
            return "lava_still";
        }
        if (name.equals("snow")) {
            return "snow";
        }
        return name;
    }

    private static int dyeColor(String name) {
        if (name.contains("WHITE")) return 0xFFE8E8E8;
        if (name.contains("ORANGE")) return 0xFFD87820;
        if (name.contains("MAGENTA")) return 0xFFB050B0;
        if (name.contains("LIGHT_BLUE")) return 0xFF6AA0D8;
        if (name.contains("YELLOW")) return 0xFFD8C020;
        if (name.contains("LIME")) return 0xFF70C020;
        if (name.contains("PINK")) return 0xFFE090B0;
        if (name.contains("GRAY") && !name.contains("LIGHT")) return 0xFF4A4A4A;
        if (name.contains("LIGHT_GRAY") || name.contains("SILVER")) return 0xFF9A9A9A;
        if (name.contains("CYAN")) return 0xFF208090;
        if (name.contains("PURPLE")) return 0xFF7020A0;
        if (name.contains("BLUE") && !name.contains("LIGHT")) return 0xFF3030A0;
        if (name.contains("BROWN")) return 0xFF6A4020;
        if (name.contains("GREEN") && !name.contains("LIME")) return 0xFF3A6A20;
        if (name.contains("RED")) return 0xFFA02020;
        if (name.contains("BLACK")) return 0xFF1A1A1A;
        return 0xFFB0B0B0;
    }
}
