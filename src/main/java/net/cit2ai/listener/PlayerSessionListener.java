package net.cit2ai.listener;

import net.cit2ai.Cit2AiPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerSessionListener implements Listener {
    private final Cit2AiPlugin plugin;

    public PlayerSessionListener(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.deliverPendingPersonalityAlerts(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.conversations().endSession(event.getPlayer().getUniqueId(), false);
    }
}
