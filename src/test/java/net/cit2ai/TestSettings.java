package net.cit2ai;

import net.cit2ai.api.ActionType;
import net.cit2ai.config.DelayFeedbackSettings;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.storage.DatabaseSettings;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

public final class TestSettings {
    private TestSettings() {
    }

    public static PluginSettings create(String baseUrl) {
        return new PluginSettings(
                baseUrl,
                "qwen3:14b",
                "nomic-embed-text",
                false,
                1000,
                3000,
                0.7,
                128,
                2048,
                4000,
                "1m",
                1,
                4,
                45,
                8.0,
                0L,
                12,
                6,
                0.2,
                false,
                true,
                true,
                true,
                8,
                10.0,
                "memory.db",
                16,
                6,
                20,
                EnumSet.allOf(ActionType.class),
                Map.of("wave", new EmoteDefinition("wave", true, "entity.villager.yes", "HEART")),
                List.of("Give me a moment."),
                "start {npc}",
                "end {npc}",
                "busy {npc}",
                "far {npc}",
                "none",
                "wait",
                "thinking {npc}",
                DatabaseSettings.sqlite("memory.db", "cit2ai_"),
                DelayFeedbackSettings.defaults()
        );
    }
}
