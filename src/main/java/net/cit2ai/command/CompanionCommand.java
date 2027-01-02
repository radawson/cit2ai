package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.avatar.AvatarEquipSlots;
import net.cit2ai.avatar.AvatarInventoryService;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CompanionCommand {
    public static final List<String> ACTIONS = List.of(
            "summon", "dismiss", "rename", "list",
            "give", "take", "inventory", "equip", "unequip", "help"
    );

    private final Cit2AiPlugin plugin;

    public CompanionCommand(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean handle(CommandSender sender, String[] args) {
        if (plugin.companions() == null || !plugin.companions().settings().enabled()) {
            sender.sendMessage("Companions are disabled.");
            return true;
        }
        if (args.length < 2 || args[1].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            if (!sender.hasPermission("cit2ai.companion.admin") && !sender.hasPermission("cit2ai.admin")) {
                sender.sendMessage("You cannot list companions.");
                return true;
            }
            if (!plugin.requireStorage(sender)) {
                return true;
            }
            plugin.replyAsync(sender, () -> plugin.companions().list());
            return true;
        }
        if (!sender.hasPermission("cit2ai.companion.use") && !sender.hasPermission("cit2ai.companion.admin")) {
            sender.sendMessage("You cannot use companions.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use companion commands, except /cit2ai companion list.");
            return true;
        }
        return switch (action) {
            case "summon" -> reply(sender, plugin.companions().summon(player, args.length >= 3 ? args[2] : null));
            case "dismiss" -> reply(sender, plugin.companions().dismiss(player));
            case "rename" -> {
                if (args.length < 3) {
                    sender.sendMessage("Usage: /cit2ai companion rename <name>");
                    yield true;
                }
                yield reply(sender, plugin.companions().rename(player, args[2]));
            }
            case "give", "take", "inventory", "equip", "unequip" -> inventory(player, action, args);
            default -> {
                sender.sendMessage("Unknown companion action. Use /cit2ai companion help.");
                yield true;
            }
        };
    }

    public List<String> complete(String[] args) {
        if (args.length == 2) {
            return prefix(ACTIONS, args[1]);
        }
        if (args.length == 4 && args[1].equalsIgnoreCase("equip")) {
            return prefix(List.of("hand", "offhand", "head", "chest", "legs", "feet"), args[3]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("unequip")) {
            return prefix(List.of("hand", "offhand", "head", "chest", "legs", "feet"), args[2]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("take")) {
            return prefix(List.of("all"), args[2]);
        }
        return List.of();
    }

    private boolean inventory(Player player, String action, String[] args) {
        AvatarInventoryService inventory = plugin.companions().inventoryFor(player);
        if (inventory == null) {
            player.sendMessage("You do not have a companion nearby.");
            return true;
        }
        return switch (action) {
            case "give" -> reply(player, inventory.giveHeld(player, player.isSneaking()));
            case "take" -> reply(player, inventory.take(player, args.length >= 3 ? join(args, 2) : ""));
            case "inventory" -> reply(player, inventory.openGui(player));
            case "equip" -> {
                AvatarEquipSlots.EquipArgs parsed = AvatarEquipSlots.parseEquipArgs(args.length >= 3 ? join(args, 2) : "");
                yield reply(player, inventory.equip(player, parsed.query(), parsed.slot()));
            }
            case "unequip" -> reply(player, inventory.unequip(player, args.length >= 3 ? args[2] : ""));
            default -> true;
        };
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("/cit2ai companion summon [name]");
        sender.sendMessage("/cit2ai companion dismiss");
        sender.sendMessage("/cit2ai companion rename <name>");
        sender.sendMessage("/cit2ai companion give | take <item|slot|all> | inventory");
        sender.sendMessage("/cit2ai companion equip <item name|slot> [hand|offhand|head|chest|legs|feet]");
        sender.sendMessage("/cit2ai companion unequip <hand|offhand|head|chest|legs|feet>");
        if (sender.hasPermission("cit2ai.companion.admin") || sender.hasPermission("cit2ai.admin")) {
            sender.sendMessage("/cit2ai companion list");
        }
    }

    private static boolean reply(CommandSender sender, String message) {
        sender.sendMessage(message);
        return true;
    }

    private static String join(String[] args, int start) {
        StringBuilder out = new StringBuilder();
        for (int i = start; i < args.length; i++) {
            if (i > start) {
                out.append(' ');
            }
            out.append(args[i]);
        }
        return out.toString();
    }

    private static List<String> prefix(List<String> options, String token) {
        String lower = token.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(option);
            }
        }
        return matches;
    }
}
