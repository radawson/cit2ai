package net.cit2ai.companion.mind;

import net.cit2ai.companion.CompanionSettings;
import net.cit2ai.config.PluginSettings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CompanionMindSettings {
    private final boolean memoryEnabled;
    private final boolean personalityEnabled;
    private final String embedModel;
    private final String embedUrl;
    private final String chatModel;
    private final String chatUrl;
    private final int maxHistoryTurns;
    private final int topK;
    private final int maxMemories;
    private final double dedupeThreshold;
    private final double recencyWeight;
    private final double importanceWeight;
    private final double relevanceWeight;
    private final double recencyDecay;
    private final int idleTimeoutSeconds;
    private final int reflectionIntervalSeconds;
    private final int personaBudget;
    private final int selfBudget;
    private final int relationshipBudget;
    private final int memoryBudget;
    private final int historyBudget;
    private final double maxStep;
    private final List<TraitSpec> traits;

    public CompanionMindSettings(
            boolean memoryEnabled,
            boolean personalityEnabled,
            String embedModel,
            String embedUrl,
            String chatModel,
            String chatUrl,
            int maxHistoryTurns,
            int topK,
            int maxMemories,
            double dedupeThreshold,
            double recencyWeight,
            double importanceWeight,
            double relevanceWeight,
            double recencyDecay,
            int idleTimeoutSeconds,
            int reflectionIntervalSeconds,
            int personaBudget,
            int selfBudget,
            int relationshipBudget,
            int memoryBudget,
            int historyBudget,
            double maxStep,
            List<TraitSpec> traits
    ) {
        this.memoryEnabled = memoryEnabled;
        this.personalityEnabled = personalityEnabled;
        this.embedModel = blankTo(embedModel, "nomic-embed-text");
        this.embedUrl = embedUrl == null ? "" : embedUrl.trim();
        this.chatModel = chatModel == null ? "" : chatModel.trim();
        this.chatUrl = chatUrl == null ? "" : chatUrl.trim();
        this.maxHistoryTurns = Math.max(2, maxHistoryTurns);
        this.topK = Math.max(1, topK);
        this.maxMemories = Math.max(4, maxMemories);
        this.dedupeThreshold = dedupeThreshold <= 0 || dedupeThreshold > 1 ? 0.92 : dedupeThreshold;
        this.recencyWeight = recencyWeight < 0 ? 0.5 : recencyWeight;
        this.importanceWeight = importanceWeight < 0 ? 1.0 : importanceWeight;
        this.relevanceWeight = relevanceWeight < 0 ? 1.0 : relevanceWeight;
        this.recencyDecay = recencyDecay <= 0 || recencyDecay > 1 ? 0.99 : recencyDecay;
        this.idleTimeoutSeconds = Math.max(15, idleTimeoutSeconds);
        this.reflectionIntervalSeconds = Math.max(30, reflectionIntervalSeconds);
        this.personaBudget = Math.max(200, personaBudget);
        this.selfBudget = Math.max(80, selfBudget);
        this.relationshipBudget = Math.max(80, relationshipBudget);
        this.memoryBudget = Math.max(80, memoryBudget);
        this.historyBudget = Math.max(80, historyBudget);
        this.maxStep = maxStep <= 0 ? 0.04 : Math.min(0.25, maxStep);
        this.traits = traits == null || traits.isEmpty() ? defaultTraits(0.05, 0.95) : List.copyOf(traits);
    }

    public static CompanionMindSettings from(
            FileConfiguration config,
            CompanionSettings companion,
            PluginSettings plugin
    ) {
        ConfigurationSection memory = config == null ? null : config.getConfigurationSection("companion.memory");
        ConfigurationSection personality = personalitySection(config);
        String embedModel = firstNonBlank(
                string(memory, "embed-model"),
                string(memory, "embedding-model"),
                plugin == null ? "" : plugin.embeddingModel(),
                "nomic-embed-text"
        );
        String embedUrl = firstNonBlank(
                string(memory, "embed-url"),
                string(memory, "endpoint"),
                companion == null ? "" : companion.ollamaBaseUrl(),
                plugin == null ? "" : plugin.ollamaBaseUrl()
        );
        String chatModel = firstNonBlank(
                string(memory, "chat-model"),
                companion == null ? "" : companion.chatModel(),
                plugin == null ? "" : plugin.chatModel()
        );
        String chatUrl = firstNonBlank(
                string(memory, "chat-url"),
                companion == null ? "" : companion.ollamaBaseUrl(),
                plugin == null ? "" : plugin.ollamaBaseUrl()
        );
        int history = memory == null
                ? (companion == null ? 8 : companion.maxHistoryTurns())
                : memory.getInt("max-history-turns", companion == null ? 8 : companion.maxHistoryTurns());
        double min = personality == null ? 0.05 : personality.getDouble("min", 0.05);
        double max = personality == null ? 0.95 : personality.getDouble("max", 0.95);
        return new CompanionMindSettings(
                memory == null || memory.getBoolean("enabled", true),
                personality == null || personality.getBoolean("enabled", true),
                embedModel,
                embedUrl,
                chatModel,
                chatUrl,
                history,
                memory == null ? 5 : memory.getInt("top-k", 5),
                memory == null ? 80 : memory.getInt("max-memories", 80),
                memory == null ? 0.92 : memory.getDouble("dedupe-threshold", 0.92),
                memory == null ? 0.5 : memory.getDouble("recency-weight", 0.5),
                memory == null ? 1.0 : memory.getDouble("importance-weight", 1.0),
                memory == null ? 1.0 : memory.getDouble("relevance-weight", 1.0),
                memory == null ? 0.99 : memory.getDouble("recency-decay", 0.99),
                memory == null ? 90 : memory.getInt("idle-timeout-seconds", 90),
                memory == null ? 300 : memory.getInt("reflection-interval-seconds", 300),
                budget(memory, "persona", 2500),
                budget(memory, "self", 400),
                budget(memory, "relationship", 600),
                budget(memory, "memories", 1200),
                budget(memory, "history", 2000),
                personality == null ? 0.04 : personality.getDouble("max-step", 0.04),
                readTraits(personality, min, max)
        );
    }

    public static CompanionMindSettings defaults() {
        return from(new org.bukkit.configuration.file.YamlConfiguration(), CompanionSettings.defaults(), null);
    }

    public List<TraitSpec> seededTraits(String personalityRaw) {
        return TraitDeriver.starter(personalityRaw, traits);
    }

    public MemoryScorer scorer() {
        return new MemoryScorer(recencyWeight, importanceWeight, relevanceWeight, recencyDecay);
    }

    public boolean memoryEnabled() { return memoryEnabled; }
    public boolean personalityEnabled() { return personalityEnabled; }
    public String embedModel() { return embedModel; }
    public String embedUrl() { return embedUrl; }
    public String chatModel() { return chatModel; }
    public String chatUrl() { return chatUrl; }
    public int maxHistoryTurns() { return maxHistoryTurns; }
    public int topK() { return topK; }
    public int maxMemories() { return maxMemories; }
    public double dedupeThreshold() { return dedupeThreshold; }
    public int idleTimeoutSeconds() { return idleTimeoutSeconds; }
    public int reflectionIntervalSeconds() { return reflectionIntervalSeconds; }
    public int personaBudget() { return personaBudget; }
    public int selfBudget() { return selfBudget; }
    public int relationshipBudget() { return relationshipBudget; }
    public int memoryBudget() { return memoryBudget; }
    public int historyBudget() { return historyBudget; }
    public double maxStep() { return maxStep; }
    public List<TraitSpec> traits() { return traits; }

    static ConfigurationSection personalitySection(FileConfiguration config) {
        if (config == null) {
            return null;
        }
        ConfigurationSection nested = config.getConfigurationSection("companion.personality");
        if (nested != null) {
            return nested;
        }
        return config.getConfigurationSection("companion.personality-traits");
    }

    public static String personalityFile(FileConfiguration config, String fallback) {
        if (config == null) {
            return fallback;
        }
        ConfigurationSection nested = config.getConfigurationSection("companion.personality");
        if (nested != null) {
            String file = nested.getString("file", fallback);
            return file == null || file.isBlank() ? fallback : file.trim();
        }
        String value = config.getString("companion.personality", fallback);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static List<TraitSpec> readTraits(ConfigurationSection personality, double min, double max) {
        Map<String, TraitSpec> specs = new LinkedHashMap<>();
        for (TraitSpec spec : defaultTraits(min, max)) {
            specs.put(spec.name(), spec);
        }
        if (personality == null) {
            return List.copyOf(specs.values());
        }
        List<String> names = personality.getStringList("traits");
        if (!names.isEmpty()) {
            specs.clear();
            for (String name : names) {
                if (name != null && !name.isBlank()) {
                    String key = name.trim().toLowerCase(Locale.ROOT);
                    specs.put(key, new TraitSpec(key, defaultSeed(key), min, max));
                }
            }
        }
        ConfigurationSection seed = personality.getConfigurationSection("seed");
        ConfigurationSection bounds = personality.getConfigurationSection("bounds");
        ConfigurationSection named = personality.getConfigurationSection("trait");
        for (String name : new ArrayList<>(specs.keySet())) {
            TraitSpec current = specs.get(name);
            double seedValue = seed == null ? current.seed() : seed.getDouble(name, current.seed());
            double traitMin = current.min();
            double traitMax = current.max();
            if (bounds != null && bounds.isList(name) && bounds.getDoubleList(name).size() >= 2) {
                traitMin = bounds.getDoubleList(name).get(0);
                traitMax = bounds.getDoubleList(name).get(1);
            } else if (bounds != null && bounds.isConfigurationSection(name)) {
                ConfigurationSection bound = bounds.getConfigurationSection(name);
                traitMin = bound.getDouble("min", traitMin);
                traitMax = bound.getDouble("max", traitMax);
            }
            if (named != null && named.isConfigurationSection(name)) {
                ConfigurationSection trait = named.getConfigurationSection(name);
                seedValue = trait.getDouble("seed", seedValue);
                traitMin = trait.getDouble("min", traitMin);
                traitMax = trait.getDouble("max", traitMax);
            }
            specs.put(name, new TraitSpec(name, seedValue, traitMin, traitMax));
        }
        if (named != null) {
            for (String name : named.getKeys(false)) {
                String key = name.trim().toLowerCase(Locale.ROOT);
                if (specs.containsKey(key) || !named.isConfigurationSection(key)) {
                    continue;
                }
                ConfigurationSection trait = named.getConfigurationSection(key);
                specs.put(key, new TraitSpec(
                        key,
                        trait.getDouble("seed", defaultSeed(key)),
                        trait.getDouble("min", min),
                        trait.getDouble("max", max)
                ));
            }
        }
        return specs.isEmpty() ? defaultTraits(min, max) : List.copyOf(specs.values());
    }

    static List<TraitSpec> defaultTraits(double min, double max) {
        return List.of(
                new TraitSpec("boldness", 0.45, min, max),
                new TraitSpec("playfulness", 0.55, min, max),
                new TraitSpec("warmth", 0.70, min, max),
                new TraitSpec("curiosity", 0.65, min, max),
                new TraitSpec("formality", 0.30, min, max)
        );
    }

    private static double defaultSeed(String name) {
        return switch (name) {
            case "boldness" -> 0.45;
            case "playfulness" -> 0.55;
            case "warmth" -> 0.70;
            case "curiosity" -> 0.65;
            case "formality" -> 0.30;
            default -> 0.50;
        };
    }

    private static int budget(ConfigurationSection memory, String key, int fallback) {
        if (memory == null) {
            return fallback;
        }
        ConfigurationSection budgets = memory.getConfigurationSection("prompt-budget");
        if (budgets != null) {
            return budgets.getInt(key, fallback);
        }
        return memory.getInt("prompt-" + key + "-chars", fallback);
    }

    private static String string(ConfigurationSection section, String key) {
        return section == null ? "" : section.getString(key, "");
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }
}
