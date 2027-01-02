package net.cit2ai.config;

import net.cit2ai.api.ActionType;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.storage.DatabaseSettings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PluginSettings {
    private final String ollamaBaseUrl;
    private final String chatModel;
    private final String embeddingModel;
    private final boolean think;
    private final int connectTimeoutMs;
    private final int requestTimeoutMs;
    private final double temperature;
    private final int maxOutputTokens;
    private final int maxContextTokens;
    private final int maxPromptChars;
    private final String keepAlive;
    private final int maxActiveGenerations;
    private final int maxQueuedGenerations;
    private final int conversationTimeoutSeconds;
    private final double maxDistance;
    private final long playerCooldownMs;
    private final int maxHistoryTurns;
    private final int maxRetrievedMemories;
    private final double memorySimilarityThreshold;
    private final boolean bystandersHear;
    private final boolean cancelVanillaChat;
    private final boolean lookAtPlayer;
    private final boolean pauseNavigation;
    private final int followDurationSeconds;
    private final double followMaxDistance;
    private final String databaseFile;
    private final int summarizeAfterTurns;
    private final int summarizeKeepRecentTurns;
    private final int summarizeIntervalSeconds;
    private final Set<ActionType> defaultAllowedActions;
    private final Map<String, EmoteDefinition> defaultEmotes;
    private final List<String> fallbackLines;
    private final String sessionStarted;
    private final String sessionEnded;
    private final String npcBusy;
    private final String tooFar;
    private final String noNpc;
    private final String cooldown;
    private final String thinking;
    private final DatabaseSettings database;
    private final DelayFeedbackSettings delayFeedback;

    public PluginSettings(
            String ollamaBaseUrl,
            String chatModel,
            String embeddingModel,
            boolean think,
            int connectTimeoutMs,
            int requestTimeoutMs,
            double temperature,
            int maxOutputTokens,
            int maxContextTokens,
            int maxPromptChars,
            String keepAlive,
            int maxActiveGenerations,
            int maxQueuedGenerations,
            int conversationTimeoutSeconds,
            double maxDistance,
            long playerCooldownMs,
            int maxHistoryTurns,
            int maxRetrievedMemories,
            double memorySimilarityThreshold,
            boolean bystandersHear,
            boolean cancelVanillaChat,
            boolean lookAtPlayer,
            boolean pauseNavigation,
            int followDurationSeconds,
            double followMaxDistance,
            String databaseFile,
            int summarizeAfterTurns,
            int summarizeKeepRecentTurns,
            int summarizeIntervalSeconds,
            Set<ActionType> defaultAllowedActions,
            Map<String, EmoteDefinition> defaultEmotes,
            List<String> fallbackLines,
            String sessionStarted,
            String sessionEnded,
            String npcBusy,
            String tooFar,
            String noNpc,
            String cooldown,
            String thinking,
            DatabaseSettings database,
            DelayFeedbackSettings delayFeedback
    ) {
        this.ollamaBaseUrl = ollamaBaseUrl;
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
        this.think = think;
        this.connectTimeoutMs = connectTimeoutMs;
        this.requestTimeoutMs = requestTimeoutMs;
        this.temperature = temperature;
        this.maxOutputTokens = maxOutputTokens;
        this.maxContextTokens = maxContextTokens;
        this.maxPromptChars = maxPromptChars;
        this.keepAlive = keepAlive;
        this.maxActiveGenerations = maxActiveGenerations;
        this.maxQueuedGenerations = maxQueuedGenerations;
        this.conversationTimeoutSeconds = conversationTimeoutSeconds;
        this.maxDistance = maxDistance;
        this.playerCooldownMs = playerCooldownMs;
        this.maxHistoryTurns = maxHistoryTurns;
        this.maxRetrievedMemories = maxRetrievedMemories;
        this.memorySimilarityThreshold = memorySimilarityThreshold;
        this.bystandersHear = bystandersHear;
        this.cancelVanillaChat = cancelVanillaChat;
        this.lookAtPlayer = lookAtPlayer;
        this.pauseNavigation = pauseNavigation;
        this.followDurationSeconds = followDurationSeconds;
        this.followMaxDistance = followMaxDistance;
        this.databaseFile = databaseFile;
        this.summarizeAfterTurns = summarizeAfterTurns;
        this.summarizeKeepRecentTurns = summarizeKeepRecentTurns;
        this.summarizeIntervalSeconds = summarizeIntervalSeconds;
        this.defaultAllowedActions = Set.copyOf(defaultAllowedActions);
        this.defaultEmotes = Map.copyOf(defaultEmotes);
        this.fallbackLines = List.copyOf(fallbackLines);
        this.sessionStarted = sessionStarted;
        this.sessionEnded = sessionEnded;
        this.npcBusy = npcBusy;
        this.tooFar = tooFar;
        this.noNpc = noNpc;
        this.cooldown = cooldown;
        this.thinking = thinking;
        this.database = database == null ? DatabaseSettings.sqlite("memory.db", "cit2ai_") : database;
        this.delayFeedback = delayFeedback == null ? DelayFeedbackSettings.defaults() : delayFeedback;
    }

    public static PluginSettings from(FileConfiguration config) {
        List<String> fallbacks = config.getStringList("fallback-lines");
        if (fallbacks.isEmpty()) {
            fallbacks = List.of("Give me a moment, I lost my train of thought.");
        }
        return new PluginSettings(
                trimSlash(config.getString("ollama.base-url", "http://10.10.15.145:11434")),
                config.getString("ollama.chat-model", "qwen3:14b"),
                config.getString("ollama.embedding-model", "nomic-embed-text"),
                config.getBoolean("ollama.think", false),
                config.getInt("ollama.connect-timeout-ms", 3000),
                config.getInt("ollama.request-timeout-ms", 45000),
                config.getDouble("ollama.temperature", 0.7),
                config.getInt("ollama.max-output-tokens", 256),
                config.getInt("ollama.max-context-tokens", 4096),
                config.getInt("ollama.max-prompt-chars", 12000),
                config.getString("ollama.keep-alive", "10m"),
                Math.max(1, config.getInt("queue.max-active-generations", 1)),
                Math.max(0, config.getInt("queue.max-queued-generations", 8)),
                Math.max(5, config.getInt("conversation.timeout-seconds", 45)),
                config.getDouble("conversation.max-distance", 8.0),
                Math.max(0L, config.getLong("conversation.player-cooldown-ms", 1500L)),
                Math.max(2, config.getInt("conversation.max-history-turns", 12)),
                Math.max(0, config.getInt("conversation.max-retrieved-memories", 6)),
                config.getDouble("conversation.memory-similarity-threshold", 0.35),
                config.getBoolean("conversation.bystanders-hear", false),
                config.getBoolean("conversation.cancel-vanilla-chat", true),
                config.getBoolean("conversation.look-at-player", true),
                config.getBoolean("conversation.pause-navigation", true),
                Math.max(1, config.getInt("follow.duration-seconds", 8)),
                config.getDouble("follow.max-distance", 10.0),
                config.getString("memory.database-file", "memory.db"),
                Math.max(4, config.getInt("memory.summarize-after-turns", 16)),
                Math.max(2, config.getInt("memory.summarize-keep-recent-turns", 6)),
                Math.max(5, config.getInt("memory.summarize-interval-seconds", 20)),
                readActions(config.getStringList("defaults.allowed-actions")),
                readEmotes(config.getConfigurationSection("defaults.emotes")),
                fallbacks,
                config.getString("messages.session-started", "<gray>You begin talking with <white>{npc}</white>.</gray>"),
                config.getString("messages.session-ended", "<gray>The conversation with <white>{npc}</white> ends.</gray>"),
                config.getString("messages.npc-busy", "<gray>{npc} is already speaking with someone else.</gray>"),
                config.getString("messages.too-far", "<gray>You are too far away to keep talking with <white>{npc}</white>.</gray>"),
                config.getString("messages.no-npc", "<gray>No cit2ai NPC is nearby. Right-click one, or stand closer.</gray>"),
                config.getString("messages.cooldown", "<gray>Wait a moment before speaking again.</gray>"),
                config.getString("messages.thinking", "<dark_gray>{npc} is considering a reply...</dark_gray>"),
                DatabaseSettings.from(config),
                DelayFeedbackSettings.from(config)
        );
    }

    public static Set<ActionType> readActions(List<String> raw) {
        EnumSet<ActionType> actions = EnumSet.noneOf(ActionType.class);
        if (raw != null) {
            for (String entry : raw) {
                ActionType.fromWire(entry).ifPresent(actions::add);
            }
        }
        if (actions.isEmpty()) {
            actions.add(ActionType.NONE);
            actions.add(ActionType.LOOK_AT_PLAYER);
            actions.add(ActionType.GIVE_INFO);
        }
        return actions;
    }

    public static Map<String, EmoteDefinition> readEmotes(ConfigurationSection section) {
        Map<String, EmoteDefinition> emotes = new LinkedHashMap<>();
        if (section == null) {
            emotes.put("wave", new EmoteDefinition("wave", true, "ENTITY_VILLAGER_YES", "HAPPY_VILLAGER"));
            return emotes;
        }
        for (String key : section.getKeys(false)) {
            ConfigurationSection emote = section.getConfigurationSection(key);
            if (emote == null) {
                continue;
            }
            String name = NpcProfileName.normalize(key);
            emotes.put(name, new EmoteDefinition(
                    name,
                    emote.getBoolean("swing", true),
                    emote.getString("sound", ""),
                    emote.getString("particle", "")
            ));
        }
        return emotes;
    }

    private static String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return "http://10.10.15.145:11434";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    public PluginSettings withOllama(String baseUrl, String model) {
        return withOllama(baseUrl, model, embeddingModel);
    }

    public PluginSettings withOllama(String baseUrl, String model, String embedModel) {
        String url = baseUrl == null || baseUrl.isBlank() ? ollamaBaseUrl : trimSlash(baseUrl);
        String chat = model == null || model.isBlank() ? chatModel : model.trim();
        String embed = embedModel == null || embedModel.isBlank() ? embeddingModel : embedModel.trim();
        return new PluginSettings(
                url,
                chat,
                embed,
                think,
                connectTimeoutMs,
                requestTimeoutMs,
                temperature,
                maxOutputTokens,
                maxContextTokens,
                maxPromptChars,
                keepAlive,
                maxActiveGenerations,
                maxQueuedGenerations,
                conversationTimeoutSeconds,
                maxDistance,
                playerCooldownMs,
                maxHistoryTurns,
                maxRetrievedMemories,
                memorySimilarityThreshold,
                bystandersHear,
                cancelVanillaChat,
                lookAtPlayer,
                pauseNavigation,
                followDurationSeconds,
                followMaxDistance,
                databaseFile,
                summarizeAfterTurns,
                summarizeKeepRecentTurns,
                summarizeIntervalSeconds,
                defaultAllowedActions,
                defaultEmotes,
                fallbackLines,
                sessionStarted,
                sessionEnded,
                npcBusy,
                tooFar,
                noNpc,
                cooldown,
                thinking,
                database,
                delayFeedback
        );
    }

    public String ollamaBaseUrl() { return ollamaBaseUrl; }
    public String chatModel() { return chatModel; }
    public String embeddingModel() { return embeddingModel; }
    public boolean think() { return think; }
    public int connectTimeoutMs() { return connectTimeoutMs; }
    public int requestTimeoutMs() { return requestTimeoutMs; }
    public double temperature() { return temperature; }
    public int maxOutputTokens() { return maxOutputTokens; }
    public int maxContextTokens() { return maxContextTokens; }
    public int maxPromptChars() { return maxPromptChars; }
    public String keepAlive() { return keepAlive; }
    public int maxActiveGenerations() { return maxActiveGenerations; }
    public int maxQueuedGenerations() { return maxQueuedGenerations; }
    public int conversationTimeoutSeconds() { return conversationTimeoutSeconds; }
    public double maxDistance() { return maxDistance; }
    public long playerCooldownMs() { return playerCooldownMs; }
    public int maxHistoryTurns() { return maxHistoryTurns; }
    public int maxRetrievedMemories() { return maxRetrievedMemories; }
    public double memorySimilarityThreshold() { return memorySimilarityThreshold; }
    public boolean bystandersHear() { return bystandersHear; }
    public boolean cancelVanillaChat() { return cancelVanillaChat; }
    public boolean lookAtPlayer() { return lookAtPlayer; }
    public boolean pauseNavigation() { return pauseNavigation; }
    public int followDurationSeconds() { return followDurationSeconds; }
    public double followMaxDistance() { return followMaxDistance; }
    public int summarizeAfterTurns() { return summarizeAfterTurns; }
    public int summarizeKeepRecentTurns() { return summarizeKeepRecentTurns; }
    public int summarizeIntervalSeconds() { return summarizeIntervalSeconds; }
    public Set<ActionType> defaultAllowedActions() { return defaultAllowedActions; }
    public Map<String, EmoteDefinition> defaultEmotes() { return defaultEmotes; }
    public List<String> fallbackLines() { return fallbackLines; }
    public String sessionStarted() { return sessionStarted; }
    public String sessionEnded() { return sessionEnded; }
    public String npcBusy() { return npcBusy; }
    public String tooFar() { return tooFar; }
    public String noNpc() { return noNpc; }
    public String cooldown() { return cooldown; }
    public String thinking() { return thinking; }
    public DatabaseSettings database() { return database; }
    public String databaseFile() { return database.sqliteFile(); }
    public DelayFeedbackSettings delayFeedback() { return delayFeedback; }
    public int warmupTimeoutMs() { return delayFeedback.warmupTimeoutMs(); }

    private static final class NpcProfileName {
        private static String normalize(String name) {
            return name.trim().toLowerCase();
        }
    }
}
