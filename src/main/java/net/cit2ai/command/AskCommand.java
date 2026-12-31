package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class AskCommand implements CommandExecutor {
    private final Cit2AiPlugin plugin;

    public AskCommand(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can ask the avatar.");
            return true;
        }
        if (!player.hasPermission("cit2ai.avatar.ask")) {
            player.sendMessage("You cannot ask the avatar.");
            return true;
        }
        if (plugin.avatar() == null || plugin.avatar().npc() == null || !plugin.avatar().npc().isSpawned()) {
            player.sendMessage("The avatar is not here right now.");
            return true;
        }
        if (!plugin.avatar().canAddress(player)) {
            player.sendMessage("You are too far away to ask " + plugin.avatar().npc().getName() + ".");
            return true;
        }
        String message = args.length == 0 ? "" : String.join(" ", args);
        plugin.avatar().onAddressedChat(player, "/ask " + message);
        player.sendMessage("Asked " + plugin.avatar().npc().getName() + ".");
        return true;
    }
}
