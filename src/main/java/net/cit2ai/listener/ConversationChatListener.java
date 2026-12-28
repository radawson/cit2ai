package net.cit2ai.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.conversation.ConversationService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

public final class ConversationChatListener implements Listener {
    private final Cit2AiPlugin plugin;

    public ConversationChatListener(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (!plugin.sessions().isTalking(player.getUniqueId())) {
            return;
        }
        String message = ConversationService.plain(event.originalMessage()).trim();
        if (plugin.settings().cancelVanillaChat()) {
            event.setCancelled(true);
        }
        if (message.isBlank()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> plugin.conversations().handlePlayerMessage(player, message));
    }
}
