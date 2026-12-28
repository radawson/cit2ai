package net.cit2ai.action;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.api.ActionType;
import net.cit2ai.api.NpcActionExecutor;
import net.cit2ai.api.ValidatedAction;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.personality.NpcProfile;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

public final class SafeNpcActionExecutor implements NpcActionExecutor {
    private final Cit2AiPlugin plugin;

    public SafeNpcActionExecutor(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(UUID npcId, UUID playerId, ValidatedAction action) {
        Bukkit.getScheduler().runTask(plugin, () -> executeSync(npcId, playerId, action));
    }

    private void executeSync(UUID npcId, UUID playerId, ValidatedAction action) {
        Player player = Bukkit.getPlayer(playerId);
        NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(npcId);
        if (player == null || !player.isOnline() || npc == null || !npc.isSpawned()) {
            return;
        }
        if (player.getWorld() != npc.getEntity().getWorld()) {
            return;
        }
        if (player.getLocation().distance(npc.getEntity().getLocation()) > plugin.settings().maxDistance() + 2.0) {
            return;
        }
        NpcProfile profile = plugin.profileFor(npc);
        ActionType type = action.action();
        switch (type) {
            case LOOK_AT_PLAYER, GIVE_INFO, NONE -> plugin.motion().lookAt(npc, player);
            case WALK_TO -> {
                if (profile.hasWaypoint(action.target())) {
                    plugin.motion().walkTo(npc, profile.waypoint(action.target()));
                }
            }
            case FOLLOW -> plugin.motion().follow(npc, player);
            case EMOTE -> playEmote(npc, profile.emote(action.target()));
        }
    }

    private void playEmote(NPC npc, EmoteDefinition emote) {
        if (emote == null || npc.getEntity() == null) {
            return;
        }
        Location location = npc.getEntity().getLocation();
        if (emote.swing() && npc.getEntity() instanceof LivingEntity living) {
            living.swingMainHand();
        }
        if (emote.sound() != null && !emote.sound().isBlank()) {
            Sound sound = resolveSound(emote.sound());
            if (sound != null) {
                location.getWorld().playSound(location, sound, 1.0f, 1.0f);
            }
        }
        if (emote.particle() != null && !emote.particle().isBlank()) {
            try {
                Particle particle = Particle.valueOf(emote.particle().trim().toUpperCase(Locale.ROOT));
                location.getWorld().spawnParticle(particle, location.clone().add(0, 1.8, 0), 6, 0.25, 0.25, 0.25, 0.01);
            } catch (IllegalArgumentException ignored) {
                // Unknown particle names are ignored.
            }
        }
    }

    private static Sound resolveSound(String raw) {
        String trimmed = raw.trim();
        NamespacedKey key;
        if (trimmed.contains(":") || trimmed.contains(".")) {
            key = NamespacedKey.fromString(trimmed.toLowerCase(Locale.ROOT));
        } else {
            key = NamespacedKey.minecraft(trimmed.toLowerCase(Locale.ROOT).replace('_', '.'));
        }
        if (key == null) {
            return null;
        }
        return Registry.SOUND_EVENT.get(key);
    }
}
