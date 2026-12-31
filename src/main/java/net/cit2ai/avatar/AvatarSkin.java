package net.cit2ai.avatar;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Locale;
import java.util.Map;

/**
 * Avatar skin selection. The NPC display name never chooses the skin.
 * {@code none}/blank keeps a fixed default; a player name borrows that skin;
 * texture value plus signature applies Mineskin-style data.
 */
public record AvatarSkin(Kind kind, String playerName, String texture, String signature) {
    public enum Kind {
        DEFAULT,
        PLAYER,
        TEXTURE
    }

    public AvatarSkin {
        kind = kind == null ? Kind.DEFAULT : kind;
        playerName = playerName == null ? "" : playerName.trim();
        texture = texture == null ? "" : texture.trim();
        signature = signature == null ? "" : signature.trim();
        if (kind == Kind.PLAYER && playerName.isBlank()) {
            kind = Kind.DEFAULT;
        }
        if (kind == Kind.TEXTURE && (texture.isBlank() || signature.isBlank())) {
            kind = Kind.DEFAULT;
            texture = "";
            signature = "";
        }
        if (kind == Kind.DEFAULT) {
            playerName = "";
            texture = "";
            signature = "";
        }
        if (kind == Kind.PLAYER && (texture.isBlank() || signature.isBlank())) {
            texture = "";
            signature = "";
        }
    }

    public static AvatarSkin defaults() {
        return new AvatarSkin(Kind.DEFAULT, "", "", "");
    }

    public static AvatarSkin player(String name) {
        if (name == null || name.isBlank() || isNone(name)) {
            return defaults();
        }
        return new AvatarSkin(Kind.PLAYER, name.trim(), "", "");
    }

    public static AvatarSkin player(String name, String texture, String signature) {
        AvatarSkin named = player(name);
        if (named.isDefault()) {
            return named;
        }
        return new AvatarSkin(Kind.PLAYER, named.playerName(), texture, signature);
    }

    public static AvatarSkin texture(String texture, String signature) {
        return new AvatarSkin(Kind.TEXTURE, "", texture, signature);
    }

    public static AvatarSkin parse(Object raw) {
        if (raw == null) {
            return defaults();
        }
        if (raw instanceof ConfigurationSection section) {
            return parseMap(section.getValues(false));
        }
        if (raw instanceof Map<?, ?> map) {
            return parseMap(map);
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || isNone(text)) {
            return defaults();
        }
        return player(text);
    }

    public static AvatarSkin fromPersisted(String kind, String playerName, String texture, String signature) {
        Kind parsed = parseKind(kind);
        return switch (parsed) {
            case PLAYER -> player(playerName, texture, signature);
            case TEXTURE -> texture(texture, signature);
            case DEFAULT -> defaults();
        };
    }

    public String persistKind() {
        return switch (kind) {
            case PLAYER -> "player";
            case TEXTURE -> "texture";
            case DEFAULT -> "none";
        };
    }

    public String describe() {
        return switch (kind) {
            case PLAYER -> playerName;
            case TEXTURE -> "texture";
            case DEFAULT -> "none";
        };
    }

    public boolean isDefault() {
        return kind == Kind.DEFAULT;
    }

    public boolean hasCachedTexture() {
        return !texture.isBlank() && !signature.isBlank();
    }

    public boolean samePlayer(String name) {
        return kind == Kind.PLAYER && name != null && playerName.equalsIgnoreCase(name.trim());
    }

    public AvatarSkin withCache(String texture, String signature) {
        if (kind != Kind.PLAYER) {
            return this;
        }
        return player(playerName, texture, signature);
    }

    public AvatarSkin withoutCache() {
        if (kind != Kind.PLAYER) {
            return this;
        }
        return player(playerName);
    }

    private static AvatarSkin parseMap(Map<?, ?> map) {
        String texture = first(map, "texture", "value", "data");
        String signature = first(map, "signature", "sig");
        if (!texture.isBlank() && !signature.isBlank()) {
            return texture(texture, signature);
        }
        String player = first(map, "player", "name", "skin");
        if (!player.isBlank() && !isNone(player)) {
            return player(player);
        }
        return defaults();
    }

    private static Kind parseKind(String kind) {
        if (kind == null || kind.isBlank() || isNone(kind)) {
            return Kind.DEFAULT;
        }
        String value = kind.trim().toLowerCase(Locale.ROOT);
        if (value.equals("player") || value.equals("name")) {
            return Kind.PLAYER;
        }
        if (value.equals("texture") || value.equals("textures")) {
            return Kind.TEXTURE;
        }
        return Kind.DEFAULT;
    }

    private static boolean isNone(String value) {
        String text = value.trim().toLowerCase(Locale.ROOT);
        return text.equals("none") || text.equals("default") || text.equals("blank") || text.equals("clear");
    }

    private static String first(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return "";
    }
}
