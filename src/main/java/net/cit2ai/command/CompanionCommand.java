package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.avatar.AvatarEquipSlots;
import net.cit2ai.avatar.AvatarInventoryService;
import net.cit2ai.companion.CompanionService;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class CompanionCommand {
    public static final List<String> ACTIONS = List.of(
            "summon", "dismiss", "rename", "list",
            "give", "take", "inventory", "equip", "unequip",
            "memory", "forget", "traits", "reset", "help"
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
        if (action.equals("reset")) {
            return reset(sender, args);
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
            case "memory" -> memory(player, args);
            case "forget" -> forget(player, args);
            case "traits" -> traits(player);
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
        if (args.length == 3 && args[1].equalsIgnoreCase("forget")) {
            return prefix(List.of("all", "confirm"), args[2]);
        }
        if (args.length == 4 && args[1].equalsIgnoreCase("forget")) {
            return prefix(List.of("confirm"), args[3]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("reset")) {
            return prefix(List.of("confirm"), args[2]);
        }
        return List.of();
    }

    private boolean memory(Player player, String[] args) {
        CompanionService companions = plugin.companions();
        CompanionService.LiveCompanion companion = companions.ownedCompanion(player);
        boolean admin = player.hasPermission("cit2ai.companion.admin") || player.hasPermission("cit2ai.admin");
        if (companion == null && !admin) {
            player.sendMessage("You do not have a companion.");
            return true;
        }
        if (companions.mind() == null) {
            player.sendMessage("Companion memory is still starting.");
            return true;
        }
        UUID subject = player.getUniqueId();
        if (args.length >= 3) {
            if (!admin && !args[2].equalsIgnoreCase(player.getName())) {
                player.sendMessage("You can only inspect your own companion memory.");
                return true;
            }
            UUID resolved = companions.resolvePlayer(args[2]);
            if (resolved == null) {
                player.sendMessage("Unknown player.");
                return true;
            }
            subject = resolved;
        }
        if (companion == null) {
            player.sendMessage("You do not have a companion.");
            return true;
        }
        UUID companionId = companion.companionId();
        UUID playerId = subject;
        plugin.replyAsync(player, () -> companions.mind().describe(
                companionId,
                playerId,
                companions.settings().personality(),
                companions.personalityRaw()
        ));
        return true;
    }

    private boolean forget(Player player, String[] args) {
        if (args.length < 3) {
            player.sendMessage("Usage: /cit2ai companion forget <player|all>");
            return true;
        }
        CompanionService companions = plugin.companions();
        CompanionService.LiveCompanion companion = companions.ownedCompanion(player);
        boolean admin = player.hasPermission("cit2ai.companion.admin") || player.hasPermission("cit2ai.admin");
        if (companion == null) {
            player.sendMessage("You do not have a companion.");
            return true;
        }
        if (companions.mind() == null) {
            player.sendMessage("Companion memory is still starting.");
            return true;
        }
        String target = args[2];
        boolean confirm = args.length >= 4 && args[3].equalsIgnoreCase("confirm")
                || target.equalsIgnoreCase("confirm");
        if (target.equalsIgnoreCase("confirm")) {
            player.sendMessage("Usage: /cit2ai companion forget <player|all> confirm");
            return true;
        }
        String action = "forget:" + target.toLowerCase(Locale.ROOT);
        if (!confirm && !companions.takeConfirm(player.getUniqueId(), action)) {
            player.sendMessage("Run /cit2ai companion forget " + target + " confirm to erase that memory.");
            return true;
        }
        if (confirm) {
            companions.takeConfirm(player.getUniqueId(), action);
        }
        UUID companionId = companion.companionId();
        if (target.equalsIgnoreCase("all")) {
            if (!admin && !companion.ownerId().equals(player.getUniqueId())) {
                player.sendMessage("You cannot forget another companion's memory.");
                return true;
            }
            plugin.replyAsync(player, () -> {
                companions.mind().forgetAll(companionId);
                return "Companion memory for every player has been cleared. The starter personality file is unchanged.";
            });
            return true;
        }
        UUID subject = companions.resolvePlayer(target);
        if (subject == null) {
            player.sendMessage("Unknown player.");
            return true;
        }
        if (!admin && !subject.equals(player.getUniqueId())) {
            player.sendMessage("You can only forget your own companion memory.");
            return true;
        }
        plugin.replyAsync(player, () -> {
            companions.mind().forget(companionId, subject);
            return "Companion memory for that player has been cleared. The starter personality file is unchanged.";
        });
        return true;
    }

    private boolean traits(Player player) {
        CompanionService companions = plugin.companions();
        CompanionService.LiveCompanion companion = companions.ownedCompanion(player);
        if (companion == null) {
            player.sendMessage("You do not have a companion.");
            return true;
        }
        if (companions.mind() == null) {
            player.sendMessage("Companion memory is still starting.");
            return true;
        }
        UUID companionId = companion.companionId();
        plugin.replyAsync(player, () -> companions.mind().traits(
                companionId,
                companions.settings().personality(),
                companions.personalityRaw()
        ));
        return true;
    }

    private boolean reset(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.companion.admin") && !sender.hasPermission("cit2ai.admin")) {
            sender.sendMessage("You cannot reset a companion.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Stand as a player near the companion to reset it, or use the owner.");
            return true;
        }
        CompanionService companions = plugin.companions();
        CompanionService.LiveCompanion companion = companions.ownedCompanion(player);
        if (companion == null) {
            sender.sendMessage("You do not have a companion.");
            return true;
        }
        if (companions.mind() == null) {
            sender.sendMessage("Companion memory is still starting.");
            return true;
        }
        boolean confirm = args.length >= 3 && args[2].equalsIgnoreCase("confirm");
        if (!confirm && !companions.takeConfirm(player.getUniqueId(), "reset")) {
            sender.sendMessage("Run /cit2ai companion reset confirm to return this companion to its personality file starter.");
            return true;
        }
        if (confirm) {
            companions.takeConfirm(player.getUniqueId(), "reset");
        }
        UUID companionId = companion.companionId();
        plugin.replyAsync(sender, () -> {
            companions.mind().resetToStarter(
                    companionId,
                    companions.settings().personality(),
                    companions.personalityRaw()
            );
            return "Companion memory and traits were reset to the current personality file.";
        });
        return true;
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
        sender.sendMessage("/cit2ai companion memory [player]");
        sender.sendMessage("/cit2ai companion forget <player|all>");
        sender.sendMessage("/cit2ai companion traits");
        if (sender.hasPermission("cit2ai.companion.admin") || sender.hasPermission("cit2ai.admin")) {
            sender.sendMessage("/cit2ai companion list");
            sender.sendMessage("/cit2ai companion reset");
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
