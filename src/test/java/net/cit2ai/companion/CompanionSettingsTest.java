package net.cit2ai.companion;

import net.cit2ai.TestSettings;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionSettingsTest {
    @Test
    void defaultsUsePluginOllamaAndDespawnOnLogout() {
        CompanionSettings settings = CompanionSettings.from(new YamlConfiguration(), TestSettings.create("http://10.10.15.145:11434"));
        assertTrue(settings.enabled());
        assertEquals("companion", settings.personality());
        assertEquals(1, settings.maxPerPlayer());
        assertEquals(CompanionSettings.LogoutBehavior.DESPAWN, settings.logoutBehavior());
        assertEquals("http://10.10.15.145:11434", settings.ollamaBaseUrl());
        assertEquals("qwen3:14b", settings.chatModel());
        assertFalse(settings.overridesOllama(TestSettings.create("http://10.10.15.145:11434")));
    }

    @Test
    void overridesAndParkLogoutAreReadFromConfig() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("companion.enabled", false);
        config.set("companion.model", "gemma4:12b");
        config.set("companion.endpoint", "http://127.0.0.1:11434");
        config.set("companion.logout", "park");
        config.set("companion.max-per-player", 2);
        config.set("companion.follow-distance", 4.0);
        config.set("companion.chat-radius", 12.0);
        CompanionSettings settings = CompanionSettings.from(config, TestSettings.create("http://10.10.15.145:11434"));
        assertFalse(settings.enabled());
        assertEquals("gemma4:12b", settings.chatModel());
        assertEquals("http://127.0.0.1:11434", settings.ollamaBaseUrl());
        assertEquals(CompanionSettings.LogoutBehavior.PARK, settings.logoutBehavior());
        assertEquals(2, settings.maxPerPlayer());
        assertEquals(4.0, settings.followDistance());
        assertEquals(12.0, settings.chatRadius());
        assertTrue(settings.overridesOllama(TestSettings.create("http://10.10.15.145:11434")));
    }

    @Test
    void nestedPersonalityMapStillSelectsTheFileStem() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("companion.personality.file", "scout");
        config.set("companion.personality.enabled", true);
        CompanionSettings settings = CompanionSettings.from(config, TestSettings.create("http://10.10.15.145:11434"));
        assertEquals("scout", settings.personality());
    }
}
