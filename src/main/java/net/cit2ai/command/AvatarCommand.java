package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.avatar.AvatarEvent;
import net.cit2ai.avatar.AvatarNames;
import net.cit2ai.avatar.AvatarSafety;
import net.cit2ai.avatar.LocationParser;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AvatarCommand {
    public static final List<String> ACTIONS = List.of(
            "spawn", "despawn", "where", "walk", "fly", "tp", "look", "follow",
            "companion", "say", "tell", "snap", "stop", "job", "events", "abilities",
            "reload", "rename", "skin", "give", "take", "inventory", "equip", "unequip", "help"
    );

    private static final List<String> PLAYER_ACTIONS = List.of(
            "give", "take", "inventory", "equip", "unequip", "help"
    );

    private final Cit2AiPlugin plugin;

    public AvatarCommand(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean handle(CommandSender sender, String[] args) {
        boolean console = !(sender instanceof Player);
        boolean operator = sender.isOp() || console;
        boolean admin = AvatarSafety.canControl(console, operator, sender.hasPermission(AvatarSafety.PERMISSION));
        if (args.length < 2 || args[1].equalsIgnoreCase("help")) {
            sendHelp(sender, admin);
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (PLAYER_ACTIONS.contains(action) && !action.equals("help")) {
            return inventoryAction(sender, action, args);
        }
        if (!admin) {
            sender.sendMessage("You cannot control the cit2ai avatar.");
            return true;
        }
        return switch (action) {
            case "spawn" -> spawn(sender, args);
            case "despawn" -> reply(sender, plugin.avatar().despawn());
            case "where" -> reply(sender, plugin.avatar().where());
            case "walk" -> move(sender, args, false);
            case "fly" -> move(sender, args, true);
            case "tp", "teleport" -> teleport(sender, args);
            case "look" -> look(sender, args);
            case "follow" -> follow(sender, args);
            case "companion" -> companion(sender, args);
            case "say" -> say(sender, args);
            case "tell" -> tell(sender, args);
            case "snap" -> snap(sender, args);
            case "stop" -> reply(sender, plugin.avatar().stop("command"));
            case "job" -> reply(sender, plugin.avatar().jobStatus(args.length >= 3 ? args[2] : null));
            case "events" -> events(sender, args);
            case "abilities" -> reply(sender, plugin.avatar().abilities().describe(inventoryEnabled()));
            case "reload" -> reply(sender, plugin.avatar().reloadAvatar());
            case "rename" -> rename(sender, args);
            case "skin" -> skin(sender, args);
            default -> {
                sender.sendMessage("Unknown avatar action. Use /cit2ai avatar help.");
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
        if (args.length == 3 && List.of("follow", "companion", "tell").contains(args[1].toLowerCase(Locale.ROOT))) {
            List<String> names = new ArrayList<>();
            if (args[1].equalsIgnoreCase("companion")) {
                names.add("off");
            }
            Bukkit.getOnlinePlayers().forEach(player -> names.add(player.getName()));
            return prefix(names, args[2]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("skin")) {
            List<String> names = new ArrayList<>();
            names.add("clear");
            Bukkit.getOnlinePlayers().forEach(player -> names.add(player.getName()));
            return prefix(names, args[2]);
        }
        return List.of();
    }

    private boolean spawn(CommandSender sender, String[] args) {
        Location location;
        String name = AvatarNames.requestedCommandName(args);
        if (args.length >= 6) {
            LocationParser.Target target = LocationParser.parse(defaultWorld(sender), args, 2).orElse(null);
            location = target == null ? null : plugin.avatar().resolveLocation(target, false);
        } else if (sender instanceof Player player) {
            location = player.getLocation();
        } else {
            sender.sendMessage("Usage: /cit2ai avatar spawn [world] <x> <y> <z> [name]");
            return true;
        }
        return reply(sender, plugin.avatar().spawn(location, name));
    }

    private boolean move(CommandSender sender, String[] args, boolean fly) {
        LocationParser.Target target = LocationParser.parse(defaultWorld(sender), args, 2).orElse(null);
        Location location = target == null ? null : plugin.avatar().resolveLocation(target, false);
        if (location == null) {
            sender.sendMessage("Usage: /cit2ai avatar " + (fly ? "fly" : "walk") + " [world] <x> <y> <z>");
            return true;
        }
        return reply(sender, fly ? plugin.avatar().fly(location) : plugin.avatar().walk(location));
    }

    private boolean teleport(CommandSender sender, String[] args) {
        LocationParser.Target target = LocationParser.parse(defaultWorld(sender), args, 2).orElse(null);
        Location location = target == null ? null : plugin.avatar().resolveLocation(target, false);
        if (location == null) {
            sender.sendMessage("Usage: /cit2ai avatar tp [world] <x> <y> <z> [yaw] [pitch]");
            return true;
        }
        return reply(sender, plugin.avatar().teleport(location));
    }

    private boolean look(CommandSender sender, String[] args) {
        LocationParser.Target target = LocationParser.parse(defaultWorld(sender), args, 2).orElse(null);
        if (target == null) {
            sender.sendMessage("Usage: /cit2ai avatar look <x> <y> <z> | look <yaw> <pitch>");
            return true;
        }
        return reply(sender, plugin.avatar().look(target));
    }

    private boolean follow(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai avatar follow <player>");
            return true;
        }
        return reply(sender, plugin.avatar().follow(args[2]));
    }

    private boolean companion(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai avatar companion <player|off>");
            return true;
        }
        if (args[2].equalsIgnoreCase("off")) {
            return reply(sender, plugin.avatar().companionOff());
        }
        return reply(sender, plugin.avatar().companion(args[2]));
    }

    private boolean say(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai avatar say <message>");
            return true;
        }
        return reply(sender, plugin.avatar().say(join(args, 2)));
    }

    private boolean tell(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sender.sendMessage("Usage: /cit2ai avatar tell <player> <message>");
            return true;
        }
        return reply(sender, plugin.avatar().tell(args[2], join(args, 3)));
    }

    private boolean snap(CommandSender sender, String[] args) {
        LocationParser.Target target = args.length >= 7
                ? LocationParser.parse(defaultWorld(sender), args, 2).orElse(null)
                : null;
        sender.sendMessage("Capturing snapshot...");
        plugin.avatar().snap(target).whenComplete((message, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null) {
                sender.sendMessage("Snapshot failed: " + error.getMessage());
                return;
            }
            sender.sendMessage(message);
        }));
        return true;
    }

    private boolean events(CommandSender sender, String[] args) {
        long after = 0L;
        if (args.length >= 3) {
            try {
                after = Long.parseLong(args[2]);
            } catch (NumberFormatException ex) {
                sender.sendMessage("Usage: /cit2ai avatar events [afterId]");
                return true;
            }
        }
        List<AvatarEvent> events = plugin.avatar().events().after(after);
        if (events.isEmpty()) {
            sender.sendMessage("No new avatar events.");
            return true;
        }
        for (AvatarEvent event : events) {
            sender.sendMessage(event.id() + " " + event.type() + " " + event.data());
        }
        return true;
    }

    private boolean inventoryAction(CommandSender sender, String action, String[] args) {
        if (plugin.inventory() == null) {
            sender.sendMessage("Avatar inventory is not ready.");
            return true;
        }
        Player player = sender instanceof Player online ? online : null;
        return switch (action) {
            case "give" -> {
                if (player == null) {
                    sender.sendMessage("Only players can give items to the avatar.");
                    yield true;
                }
                yield reply(sender, plugin.inventory().giveHeld(player, player.isSneaking()));
            }
            case "take" -> {
                if (player == null) {
                    sender.sendMessage("Only players can take items from the avatar.");
                    yield true;
                }
                yield reply(sender, plugin.inventory().take(player, args.length >= 3 ? join(args, 2) : ""));
            }
            case "inventory" -> {
                if (player != null) {
                    yield reply(sender, plugin.inventory().openGui(player));
                }
                yield reply(sender, plugin.inventory().describe(null));
            }
            case "equip" -> {
                net.cit2ai.avatar.AvatarEquipSlots.EquipArgs parsed =
                        net.cit2ai.avatar.AvatarEquipSlots.parseEquipArgs(args.length >= 3 ? join(args, 2) : "");
                yield reply(sender, plugin.inventory().equip(player, parsed.query(), parsed.slot()));
            }
            case "unequip" -> reply(sender, plugin.inventory().unequip(player, args.length >= 3 ? args[2] : ""));
            default -> true;
        };
    }

    private void sendHelp(CommandSender sender, boolean admin) {
        sender.sendMessage("/cit2ai avatar give | take <item|slot|all> | inventory");
        sender.sendMessage("/cit2ai avatar equip <item name|slot> [hand|offhand|head|chest|legs|feet]");
        sender.sendMessage("/cit2ai avatar unequip <hand|offhand|head|chest|legs|feet>");
        if (!admin) {
            return;
        }
        sender.sendMessage("/cit2ai avatar spawn|despawn|where|stop");
        sender.sendMessage("/cit2ai avatar walk|fly|tp [world] <x> <y> <z>");
        sender.sendMessage("/cit2ai avatar look <x> <y> <z> | look <yaw> <pitch>");
        sender.sendMessage("/cit2ai avatar follow <player>");
        sender.sendMessage("/cit2ai avatar companion <player|off>");
        sender.sendMessage("/cit2ai avatar say <message>");
        sender.sendMessage("/cit2ai avatar tell <player> <message>");
        sender.sendMessage("/cit2ai avatar snap [world x y z yaw pitch]");
        sender.sendMessage("/cit2ai avatar job [id] | events [afterId] | abilities");
        sender.sendMessage("/cit2ai avatar reload | rename <name> | skin <player|clear>");
    }

    private boolean rename(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai avatar rename <name>");
            return true;
        }
        return reply(sender, plugin.avatar().rename(args[2]));
    }

    private boolean skin(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai avatar skin <player|clear>");
            return true;
        }
        return reply(sender, plugin.avatar().setSkin(args[2]));
    }

    private String defaultWorld(CommandSender sender) {
        if (sender instanceof Player player) {
            return player.getWorld().getName();
        }
        String where = plugin.avatar().where();
        if (where.startsWith("world=")) {
            int end = where.indexOf(' ');
            return end < 0 ? where.substring(6) : where.substring(6, end);
        }
        return plugin.avatarSettings().defaultWorld();
    }

    private boolean inventoryEnabled() {
        return plugin.inventory() != null && plugin.inventory().settings().enabled();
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
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
