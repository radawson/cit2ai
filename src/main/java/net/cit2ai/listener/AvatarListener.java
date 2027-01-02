package net.cit2ai.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.conversation.ConversationService;
import net.citizensnpcs.api.event.NPCDamageEvent;
import net.citizensnpcs.api.event.NPCDespawnEvent;
import net.citizensnpcs.api.event.NPCSpawnEvent;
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
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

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
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (plugin.companions() != null && plugin.companions().onAddressedChat(player, message)) {
                return;
            }
            if (!player.hasPermission("cit2ai.avatar.ask")) {
                return;
            }
            plugin.avatar().onAddressedChat(player, message);
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.avatar() != null) {
            plugin.avatar().onCompanionJoin(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (plugin.avatar() != null) {
            plugin.avatar().onCompanionQuit(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        if (plugin.avatar() != null) {
            plugin.avatar().onCompanionWorldChange(event.getPlayer());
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
        if (plugin.inventory() != null && plugin.inventory().isInventoryView(event.getInventory())) {
            return;
        }
        if (plugin.companions() != null && plugin.companions().isInventoryView(event.getInventory())) {
            return;
        }
        if (event.getPlayer() instanceof Player player
                && plugin.avatar() != null
                && plugin.avatar().isAvatar(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onNpcSpawn(NPCSpawnEvent event) {
        if (plugin.avatar() != null && plugin.inventory() != null && plugin.avatar().isAvatar(event.getNPC())) {
            plugin.inventory().applyToNpc(event.getNPC());
        }
    }

    @EventHandler
    public void onNpcDespawn(NPCDespawnEvent event) {
        if (plugin.avatar() != null && plugin.inventory() != null && plugin.avatar().isAvatar(event.getNPC())) {
            plugin.inventory().captureFromNpc(event.getNPC());
            plugin.inventory().persistSoon();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (plugin.inventory() != null && plugin.inventory().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (plugin.inventory() != null && plugin.inventory().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (plugin.inventory() != null && plugin.inventory().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
            event.setCursor(ItemStack.empty());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (plugin.avatar() != null && plugin.avatar().isAvatar(clicked)) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND && plugin.inventory() != null
                    && event.getPlayer().getInventory().getItemInMainHand() != null
                    && !event.getPlayer().getInventory().getItemInMainHand().getType().isAir()) {
                plugin.inventory().giveHeld(event.getPlayer(), event.getPlayer().isSneaking());
            }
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
