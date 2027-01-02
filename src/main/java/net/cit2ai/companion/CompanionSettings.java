package net.cit2ai.companion;

import net.cit2ai.config.PluginSettings;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Locale;

public final class CompanionSettings {
    public enum LogoutBehavior {
        DESPAWN,
        PARK
    }

    private final boolean enabled;
    private final String personality;
    private final String defaultName;
    private final double followDistance;
    private final double catchUpDistance;
    private final int maxPerPlayer;
    private final LogoutBehavior logoutBehavior;
    private final double chatRadius;
    private final boolean nearbyPlayersCanTalk;
    private final int maxHistoryTurns;
    private final String ollamaBaseUrl;
    private final String chatModel;
    private final String fallbackLine;

    public CompanionSettings(
            boolean enabled,
            String personality,
            String defaultName,
            double followDistance,
            double catchUpDistance,
            int maxPerPlayer,
            LogoutBehavior logoutBehavior,
            double chatRadius,
            boolean nearbyPlayersCanTalk,
            int maxHistoryTurns,
            String ollamaBaseUrl,
            String chatModel,
            String fallbackLine
    ) {
        this.enabled = enabled;
        this.personality = blankTo(personality, "companion");
        this.defaultName = blankTo(defaultName, "Companion");
        this.followDistance = followDistance <= 0.8 ? 3.0 : followDistance;
        this.catchUpDistance = catchUpDistance <= this.followDistance ? 18.0 : catchUpDistance;
        this.maxPerPlayer = Math.max(1, maxPerPlayer);
        this.logoutBehavior = logoutBehavior == null ? LogoutBehavior.DESPAWN : logoutBehavior;
        this.chatRadius = chatRadius <= 0 ? 32.0 : chatRadius;
        this.nearbyPlayersCanTalk = nearbyPlayersCanTalk;
        this.maxHistoryTurns = Math.max(2, maxHistoryTurns);
        this.ollamaBaseUrl = ollamaBaseUrl == null ? "" : ollamaBaseUrl.trim();
        this.chatModel = chatModel == null ? "" : chatModel.trim();
        this.fallbackLine = blankTo(fallbackLine, "The trail went quiet for a moment. Ask me again.");
    }

    public static CompanionSettings from(FileConfiguration config, PluginSettings plugin) {
        String logout = config == null ? "despawn" : config.getString("companion.logout", "despawn");
        String url = config == null ? "" : firstNonBlank(
                config.getString("companion.ollama.base-url", ""),
                config.getString("companion.endpoint", "")
        );
        String model = config == null ? "" : firstNonBlank(
                config.getString("companion.ollama.chat-model", ""),
                config.getString("companion.model", "")
        );
        if (url.isBlank() && plugin != null) {
            url = plugin.ollamaBaseUrl();
        }
        if (model.isBlank() && plugin != null) {
            model = plugin.chatModel();
        }
        return new CompanionSettings(
                config == null || config.getBoolean("companion.enabled", true),
                config == null ? "companion" : config.getString("companion.personality", "companion"),
                config == null ? "Companion" : config.getString("companion.name", "Companion"),
                config == null ? 3.0 : config.getDouble("companion.follow-distance", 3.0),
                config == null ? 18.0 : config.getDouble("companion.catch-up-distance", 18.0),
                config == null ? 1 : config.getInt("companion.max-per-player", 1),
                parseLogout(logout),
                config == null ? 32.0 : config.getDouble("companion.chat-radius", 32.0),
                config == null || config.getBoolean("companion.nearby-players", true),
                config == null ? 8 : config.getInt("companion.max-history-turns", 8),
                url,
                model,
                config == null ? "" : config.getString("companion.fallback-line", "")
        );
    }

    public static CompanionSettings defaults() {
        return from(new org.bukkit.configuration.file.YamlConfiguration(), null);
    }

    public static LogoutBehavior parseLogout(String raw) {
        if (raw == null || raw.isBlank()) {
            return LogoutBehavior.DESPAWN;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "park", "stay", "idle" -> LogoutBehavior.PARK;
            default -> LogoutBehavior.DESPAWN;
        };
    }

    public boolean enabled() { return enabled; }
    public String personality() { return personality; }
    public String defaultName() { return defaultName; }
    public double followDistance() { return followDistance; }
    public double catchUpDistance() { return catchUpDistance; }
    public int maxPerPlayer() { return maxPerPlayer; }
    public LogoutBehavior logoutBehavior() { return logoutBehavior; }
    public double chatRadius() { return chatRadius; }
    public boolean nearbyPlayersCanTalk() { return nearbyPlayersCanTalk; }
    public int maxHistoryTurns() { return maxHistoryTurns; }
    public String ollamaBaseUrl() { return ollamaBaseUrl; }
    public String chatModel() { return chatModel; }
    public String fallbackLine() { return fallbackLine; }

    public boolean overridesOllama(PluginSettings plugin) {
        if (plugin == null) {
            return !ollamaBaseUrl.isBlank() || !chatModel.isBlank();
        }
        return !ollamaBaseUrl.equals(plugin.ollamaBaseUrl()) || !chatModel.equals(plugin.chatModel());
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second == null ? "" : second.trim();
    }
}
