package net.cit2ai.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.conversation.ConversationService;
import net.citizensnpcs.api.event.NPCDamageEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

public final class AvatarListener implements Listener {
    private final Cit2AiPlugin plugin;

    public AvatarListener(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (plugin.avatar() == null) {
            return;
        }
        Player player = event.getPlayer();
        String message = ConversationService.plain(event.originalMessage()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> plugin.avatar().onAddressedChat(player, message));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        if (plugin.avatar() != null) {
            plugin.avatar().onCompanionWorldChange(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (plugin.avatar() != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.avatar().onCompanionWorldChange(event.getPlayer()), 10L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (plugin.avatar() != null && event.getTo() != null
                && event.getFrom().getWorld() != event.getTo().getWorld()) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.avatar().onCompanionWorldChange(event.getPlayer()));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onNpcDamage(NPCDamageEvent event) {
        if (plugin.avatar() != null && plugin.avatar().isAvatar(event.getNPC())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (plugin.avatar() != null && plugin.avatar().isAvatar(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (plugin.avatar() != null && plugin.avatar().isAvatar(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventory(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player
                && plugin.avatar() != null
                && plugin.avatar().isAvatar(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (plugin.avatar() != null && plugin.avatar().isAvatar(clicked)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (plugin.avatar() != null && plugin.avatar().isAvatar(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (plugin.avatar() != null && plugin.avatar().isAvatar(event.getPlayer())) {
            event.setCancelled(true);
        }
    }
}
