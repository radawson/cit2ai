package net.cit2ai.personality;

import net.cit2ai.api.ActionType;
import net.cit2ai.config.PluginSettings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reads the legacy per-NPC YAML files used before SQL storage.
 */
public final class YamlNpcBindingReader {
    private YamlNpcBindingReader() {
    }

    public static Optional<NpcBinding> loadFile(Path file) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        String uuidRaw = yaml.getString("npc-uuid");
        if (uuidRaw == null || uuidRaw.isBlank()) {
            String fileName = file.getFileName().toString();
            if (fileName.length() <= 4) {
                return Optional.empty();
            }
            uuidRaw = fileName.substring(0, fileName.length() - 4);
        }
        UUID npcId;
        try {
            npcId = UUID.fromString(uuidRaw);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        Set<ActionType> actions = EnumSet.noneOf(ActionType.class);
        List<String> rawActions = yaml.getStringList("allowed-actions");
        if (!rawActions.isEmpty()) {
            actions.addAll(PluginSettings.readActions(rawActions));
        }
        Map<String, Waypoint> waypoints = new LinkedHashMap<>();
        ConfigurationSection waypointSection = yaml.getConfigurationSection("waypoints");
        if (waypointSection != null) {
            for (String key : waypointSection.getKeys(false)) {
                ConfigurationSection point = waypointSection.getConfigurationSection(key);
                if (point == null) {
                    continue;
                }
                String name = NpcProfile.normalize(key);
                waypoints.put(name, new Waypoint(
                        name,
                        point.getString("world", "world"),
                        point.getDouble("x"),
                        point.getDouble("y"),
                        point.getDouble("z")
                ));
            }
        }
        Map<String, EmoteDefinition> emotes = yaml.isConfigurationSection("emotes")
                ? PluginSettings.readEmotes(yaml.getConfigurationSection("emotes"))
                : Map.of();
        return Optional.of(new NpcBinding(
                npcId,
                yaml.getString("personality", ""),
                yaml.getString("display-name", ""),
                actions,
                waypoints,
                emotes
        ));
    }
}
