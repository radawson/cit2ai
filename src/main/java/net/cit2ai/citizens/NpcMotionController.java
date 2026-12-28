package net.cit2ai.citizens;

import net.cit2ai.config.PluginSettings;
import net.cit2ai.personality.Waypoint;
import net.citizensnpcs.api.ai.Navigator;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class NpcMotionController {
    private final PluginSettings settings;
    private final Map<UUID, SavedMotion> saved = new ConcurrentHashMap<>();
    private final Map<UUID, FollowState> follows = new ConcurrentHashMap<>();

    public NpcMotionController(PluginSettings settings) {
        this.settings = settings;
    }

    public void beginConversation(NPC npc, Player player) {
        if (npc == null || !npc.isSpawned()) {
            return;
        }
        UUID npcId = npc.getUniqueId();
        saved.computeIfAbsent(npcId, id -> capture(npc));
        if (settings.pauseNavigation()) {
            npc.getNavigator().setPaused(true);
        }
        if (settings.lookAtPlayer() && player != null) {
            npc.faceLocation(player.getLocation());
        }
    }

    public void keepFacing(NPC npc, Player player) {
        if (npc != null && npc.isSpawned() && player != null && settings.lookAtPlayer()) {
            npc.faceLocation(player.getLocation());
        }
    }

    public void endConversation(NPC npc) {
        if (npc == null) {
            return;
        }
        follows.remove(npc.getUniqueId());
        SavedMotion motion = saved.remove(npc.getUniqueId());
        if (!npc.isSpawned()) {
            return;
        }
        Navigator navigator = npc.getNavigator();
        if (motion != null) {
            navigator.setPaused(motion.wasPaused());
            if (motion.target() != null && !motion.wasPaused()) {
                navigator.setTarget(motion.target());
            }
        } else {
            navigator.setPaused(false);
        }
    }

    public void lookAt(NPC npc, Player player) {
        if (npc != null && npc.isSpawned() && player != null) {
            npc.faceLocation(player.getLocation());
        }
    }

    public boolean walkTo(NPC npc, Waypoint waypoint) {
        if (npc == null || !npc.isSpawned() || waypoint == null) {
            return false;
        }
        World world = Bukkit.getWorld(waypoint.world());
        if (world == null) {
            return false;
        }
        Location location = new Location(world, waypoint.x(), waypoint.y(), waypoint.z());
        npc.getNavigator().setPaused(false);
        npc.getNavigator().setTarget(location);
        return true;
    }

    public boolean follow(NPC npc, Player player) {
        if (npc == null || !npc.isSpawned() || player == null || !player.isOnline()) {
            return false;
        }
        if (npc.getEntity().getWorld() != player.getWorld()) {
            return false;
        }
        if (npc.getEntity().getLocation().distance(player.getLocation()) > settings.followMaxDistance()) {
            return false;
        }
        npc.getNavigator().setPaused(false);
        npc.getNavigator().setTarget(player, false);
        follows.put(npc.getUniqueId(), new FollowState(player.getUniqueId(), System.currentTimeMillis()));
        return true;
    }

    public void tickFollows() {
        long now = System.currentTimeMillis();
        follows.entrySet().removeIf(entry -> {
            FollowState state = entry.getValue();
            if (now - state.startedAtMs() > settings.followDurationSeconds() * 1000L) {
                return true;
            }
            return false;
        });
    }

    public boolean isFollowing(UUID npcId) {
        return follows.containsKey(npcId);
    }

    private SavedMotion capture(NPC npc) {
        Navigator navigator = npc.getNavigator();
        Location target = navigator.isNavigating() ? navigator.getTargetAsLocation() : null;
        Entity entityTarget = navigator.getEntityTarget() == null ? null : navigator.getEntityTarget().getTarget();
        Location resolved = target;
        if (resolved == null && entityTarget != null) {
            resolved = entityTarget.getLocation();
        }
        return new SavedMotion(navigator.isPaused(), resolved == null ? null : resolved.clone());
    }

    private record SavedMotion(boolean wasPaused, Location target) {
    }

    private record FollowState(UUID playerId, long startedAtMs) {
    }
}
