package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class TalkCommand implements CommandExecutor {
    private final Cit2AiPlugin plugin;

    public TalkCommand(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can talk with NPCs.");
            return true;
        }
        if (!player.hasPermission("cit2ai.talk")) {
            player.sendMessage("You cannot talk with these NPCs.");
            return true;
        }
        if (!plugin.storageReady()) {
            player.sendMessage("The NPCs are still getting ready. Try again in a moment.");
            return true;
        }
        String message = args.length == 0 ? "" : String.join(" ", args);
        plugin.conversations().handleTalkCommand(player, message);
        return true;
    }
}
