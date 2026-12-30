package net.cit2ai.config;

import net.cit2ai.conversation.DelayMessageSet;
import net.cit2ai.personality.PersonalityLibrary;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record DelayFeedbackSettings(
        long indicatorDelayMs,
        boolean immediateWhenLikelySlow,
        long followupDelayMs,
        long modelStatusCacheMs,
        boolean warmupOnEnable,
        boolean warmupOnApproach,
        int warmupTimeoutMs,
        DelayMessageSet serverMessages,
        Map<String, DelayMessageSet> personalityMessages
) {
    public DelayFeedbackSettings {
        indicatorDelayMs = Math.max(0L, indicatorDelayMs);
        followupDelayMs = Math.max(0L, followupDelayMs);
        modelStatusCacheMs = Math.max(250L, modelStatusCacheMs);
        warmupTimeoutMs = Math.max(1000, warmupTimeoutMs);
        serverMessages = serverMessages == null ? defaults().serverMessages() : serverMessages;
        personalityMessages = personalityMessages == null ? Map.of() : Map.copyOf(personalityMessages);
    }

    public static DelayFeedbackSettings defaults() {
        return new DelayFeedbackSettings(
                1500L,
                true,
                15000L,
                2000L,
                true,
                true,
                120000,
                new DelayMessageSet(
                        List.of("<dark_gray>{name} is considering...</dark_gray>"),
                        List.of("<dark_gray>{name} is still thinking...</dark_gray>"),
                        List.of("<gray>{name} pauses, then cannot find the words. Try again in a moment.</gray>")
                ),
                Map.of()
        );
    }

    public static DelayFeedbackSettings from(FileConfiguration config) {
        DelayFeedbackSettings defaults = defaults();
        List<String> considering = readLines(config, "delay-messages.considering");
        if (considering.isEmpty()) {
            String legacy = config.getString("messages.thinking", "");
            if (legacy != null && !legacy.isBlank()) {
                considering = List.of(legacy);
            } else {
                considering = defaults.serverMessages().considering();
            }
        }
        List<String> thinking = readLines(config, "delay-messages.thinking");
        if (thinking.isEmpty()) {
            thinking = defaults.serverMessages().thinking();
        }
        List<String> fallback = readLines(config, "delay-messages.fallback");
        if (fallback.isEmpty()) {
            fallback = defaults.serverMessages().fallback();
        }
        Map<String, DelayMessageSet> personalities = new LinkedHashMap<>();
        ConfigurationSection section = config.getConfigurationSection("delay-messages.personalities");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection personality = section.getConfigurationSection(key);
                if (personality == null) {
                    continue;
                }
                personalities.put(PersonalityLibrary.normalizeName(key), new DelayMessageSet(
                        personality.getStringList("considering"),
                        personality.getStringList("thinking"),
                        personality.getStringList("fallback")
                ));
            }
        }
        boolean followupEnabled = config.getBoolean("conversation.delay-followup-enabled", true);
        long followupMs = Math.max(0L, config.getLong("conversation.delay-followup-ms", defaults.followupDelayMs()));
        return new DelayFeedbackSettings(
                Math.max(0L, config.getLong("conversation.delay-indicator-ms", defaults.indicatorDelayMs())),
                config.getBoolean("conversation.delay-indicator-immediate-when-slow", defaults.immediateWhenLikelySlow()),
                followupEnabled ? followupMs : 0L,
                Math.max(250L, config.getLong("ollama.model-status-cache-ms", defaults.modelStatusCacheMs())),
                config.getBoolean("ollama.warmup-on-enable", defaults.warmupOnEnable()),
                config.getBoolean("ollama.warmup-on-approach", defaults.warmupOnApproach()),
                Math.max(1000, config.getInt("ollama.warmup-timeout-ms", defaults.warmupTimeoutMs())),
                new DelayMessageSet(considering, thinking, fallback),
                personalities
        );
    }

    public DelayMessageSet personalityMessages(String personalityName) {
        if (personalityName == null || personalityName.isBlank()) {
            return DelayMessageSet.empty();
        }
        DelayMessageSet found = personalityMessages.get(PersonalityLibrary.normalizeName(personalityName));
        return found == null ? DelayMessageSet.empty() : found;
    }

    private static List<String> readLines(FileConfiguration config, String path) {
        List<String> list = config.getStringList(path);
        if (!list.isEmpty()) {
            return list;
        }
        String single = config.getString(path);
        if (single != null && !single.isBlank()) {
            return List.of(single);
        }
        return List.of();
    }
}
