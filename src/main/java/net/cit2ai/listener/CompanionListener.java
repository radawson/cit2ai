package net.cit2ai.listener;

import net.cit2ai.Cit2AiPlugin;
import net.citizensnpcs.api.event.NPCDamageEvent;
import net.citizensnpcs.api.event.NPCDespawnEvent;
import net.citizensnpcs.api.event.NPCSpawnEvent;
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
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class CompanionListener implements Listener {
    private final Cit2AiPlugin plugin;

    public CompanionListener(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.companions() != null) {
            plugin.companions().onOwnerJoin(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (plugin.companions() != null) {
            plugin.companions().onOwnerQuit(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        if (plugin.companions() != null) {
            plugin.companions().onOwnerWorldChange(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onNpcDamage(NPCDamageEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getNPC())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventory(InventoryOpenEvent event) {
        if (plugin.companions() != null && plugin.companions().isInventoryView(event.getInventory())) {
            return;
        }
        if (event.getPlayer() instanceof Player player
                && plugin.companions() != null
                && plugin.companions().isCompanion(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onNpcSpawn(NPCSpawnEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getNPC())) {
            plugin.companions().applyInventory(event.getNPC());
        }
    }

    @EventHandler
    public void onNpcDespawn(NPCDespawnEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getNPC())) {
            plugin.companions().captureInventory(event.getNPC());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (plugin.companions() != null && plugin.companions().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (plugin.companions() != null && plugin.companions().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (plugin.companions() != null && plugin.companions().isInventoryView(event.getView().getTopInventory())) {
            event.setCancelled(true);
            event.setCursor(ItemStack.empty());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (plugin.companions() != null && plugin.companions().isCompanion(clicked)) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND
                    && event.getPlayer().getInventory().getItemInMainHand() != null
                    && !event.getPlayer().getInventory().getItemInMainHand().getType().isAir()) {
                plugin.companions().giveHeld(event.getPlayer(), event.getPlayer().isSneaking(), clicked);
            } else if (event.getHand() == EquipmentSlot.HAND) {
                plugin.companions().greet(event.getPlayer(), clicked);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (plugin.companions() != null && plugin.companions().isCompanion(event.getPlayer())) {
            event.setCancelled(true);
        }
    }
}
