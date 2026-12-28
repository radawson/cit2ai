package net.cit2ai.personality;

import net.cit2ai.api.ActionType;
import net.cit2ai.config.PluginSettings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores per-NPC YAML bindings keyed by Citizens NPC UUID.
 * Shared personality text stays in personalities/.
 */
public final class NpcBindingStore {
    private final Path folder;
    private final Map<UUID, NpcBinding> bindings = new ConcurrentHashMap<>();

    public NpcBindingStore(Path folder) {
        this.folder = folder;
    }

    public Path folder() {
        return folder;
    }

    public synchronized void reload() {
        try {
            Files.createDirectories(folder);
            bindings.clear();
            File[] files = folder.toFile().listFiles((dir, name) -> name.endsWith(".yml"));
            if (files == null) {
                return;
            }
            for (File file : files) {
                loadFile(file.toPath()).ifPresent(binding -> bindings.put(binding.npcId(), binding));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to load NPC bindings from " + folder, ex);
        }
    }

    public Optional<NpcBinding> find(UUID npcId) {
        return Optional.ofNullable(bindings.get(npcId));
    }

    public NpcBinding getOrCreate(UUID npcId, String displayName) {
        return bindings.computeIfAbsent(npcId, id -> NpcBinding.create(id, "", displayName));
    }

    public synchronized void save(NpcBinding binding) {
        bindings.put(binding.npcId(), binding);
        try {
            Files.createDirectories(folder);
            Path file = folder.resolve(binding.npcId() + ".yml");
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("npc-uuid", binding.npcId().toString());
            yaml.set("personality", binding.personality());
            yaml.set("display-name", binding.displayName());
            if (!binding.allowedActions().isEmpty()) {
                yaml.set("allowed-actions", binding.allowedActions().stream().map(ActionType::wireName).toList());
            }
            if (!binding.waypoints().isEmpty()) {
                for (Waypoint waypoint : binding.waypoints().values()) {
                    String path = "waypoints." + waypoint.name();
                    yaml.set(path + ".world", waypoint.world());
                    yaml.set(path + ".x", waypoint.x());
                    yaml.set(path + ".y", waypoint.y());
                    yaml.set(path + ".z", waypoint.z());
                }
            }
            if (!binding.emotes().isEmpty()) {
                for (EmoteDefinition emote : binding.emotes().values()) {
                    String path = "emotes." + emote.name();
                    yaml.set(path + ".swing", emote.swing());
                    yaml.set(path + ".sound", emote.sound());
                    yaml.set(path + ".particle", emote.particle());
                }
            }
            yaml.save(file.toFile());
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to save NPC binding for " + binding.npcId(), ex);
        }
    }

    public synchronized void delete(UUID npcId) {
        bindings.remove(npcId);
        try {
            Files.deleteIfExists(folder.resolve(npcId + ".yml"));
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to delete NPC binding for " + npcId, ex);
        }
    }

    public List<NpcBinding> all() {
        return new ArrayList<>(bindings.values());
    }

    private Optional<NpcBinding> loadFile(Path file) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        String uuidRaw = yaml.getString("npc-uuid");
        if (uuidRaw == null || uuidRaw.isBlank()) {
            String fileName = file.getFileName().toString();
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
