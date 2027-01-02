package net.cit2ai.command;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.citizens.Cit2AiTrait;
import net.cit2ai.conversation.DelayMessageSet;
import net.cit2ai.personality.NpcBinding;
import net.cit2ai.personality.PersonalityLibrary;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

public final class Cit2AiCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBCOMMANDS = List.of(
            "create", "assign", "personality", "personalities", "attach", "detach",
            "reload", "list", "inspect", "memory", "status", "avatar", "companion", "delaymsg", "persona", "help"
    );

    private final Cit2AiPlugin plugin;

    public Cit2AiCommand(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!sub.equals("avatar") && !sub.equals("companion") && !sender.hasPermission("cit2ai.admin")
                && !hasAnyAdminChild(sender)) {
            sender.sendMessage("You cannot use that cit2ai command.");
            return true;
        }
        return switch (sub) {
            case "create" -> create(sender, args);
            case "assign", "personality" -> assign(sender, args);
            case "personalities" -> personalities(sender);
            case "attach" -> attach(sender, args);
            case "detach" -> detach(sender, args);
            case "reload" -> reload(sender, args);
            case "list" -> list(sender);
            case "inspect" -> inspect(sender, args);
            case "memory" -> memory(sender, args);
            case "status" -> status(sender);
            case "avatar" -> new AvatarCommand(plugin).handle(sender, args);
            case "companion" -> new CompanionCommand(plugin).handle(sender, args);
            case "delaymsg" -> delayMsg(sender, args);
            case "persona" -> persona(sender, args);
            default -> {
                sender.sendMessage("Unknown subcommand. Use /cit2ai help.");
                yield true;
            }
        };
    }

    private boolean create(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.create")) {
            sender.sendMessage("You cannot create cit2ai NPCs.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can create NPCs at their location.");
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage("Usage: /cit2ai create <npcName> <personality> [type]");
            return true;
        }
        String npcName = args[1];
        String personality = PersonalityLibrary.normalizeName(args[2]);
        if (!plugin.personalities().exists(personality)) {
            sender.sendMessage("Unknown personality '" + personality + "'. Use /cit2ai personalities.");
            return true;
        }
        EntityType type = EntityType.PLAYER;
        if (args.length >= 4) {
            try {
                type = EntityType.valueOf(args[3].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                sender.sendMessage("Unknown entity type: " + args[3]);
                return true;
            }
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(type, npcName);
        npc.spawn(player.getLocation());
        npc.getOrAddTrait(Cit2AiTrait.class).setPersonality(personality);
        NpcBinding binding = NpcBinding.create(npc.getUniqueId(), personality, npcName);
        plugin.saveBinding(binding);
        sender.sendMessage("Created " + npcName + " with personality " + personality + " (id " + npc.getId() + ").");
        return true;
    }

    private boolean assign(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.assign")) {
            sender.sendMessage("You cannot assign personalities.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Usage: /cit2ai " + args[0] + " <personality> [npcId|name]");
            return true;
        }
        String personality = PersonalityLibrary.normalizeName(args[1]);
        if (!plugin.personalities().exists(personality)) {
            sender.sendMessage("Unknown personality '" + personality + "'. Use /cit2ai personalities.");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = resolveNpc(sender, args.length >= 3 ? args[2] : null);
        if (npc == null) {
            sender.sendMessage("Select an NPC, or pass an NPC id or name.");
            return true;
        }
        Cit2AiTrait trait = npc.getOrAddTrait(Cit2AiTrait.class);
        trait.setPersonality(personality);
        NpcBinding binding = plugin.bindings().getOrCreate(npc.getUniqueId(), npc.getName());
        binding.setPersonality(personality);
        if (binding.displayName().isBlank()) {
            binding.setDisplayName(npc.getName());
        }
        plugin.saveBinding(binding);
        sender.sendMessage("Assigned personality " + personality + " to " + npc.getName() + ".");
        return true;
    }

    private boolean personalities(CommandSender sender) {
        if (!sender.hasPermission("cit2ai.admin.inspect") && !sender.hasPermission("cit2ai.admin")) {
            sender.sendMessage("You cannot list personalities.");
            return true;
        }
        List<String> names = plugin.personalities().names();
        if (names.isEmpty()) {
            sender.sendMessage("No personality files found in plugins/cit2ai/personalities.");
            return true;
        }
        sender.sendMessage("Personalities: " + String.join(", ", names));
        return true;
    }

    private boolean attach(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.assign")) {
            sender.sendMessage("You cannot attach the cit2ai trait.");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = resolveNpc(sender, args.length >= 2 ? args[1] : null);
        if (npc == null) {
            sender.sendMessage("Select an NPC, or pass an NPC id or name.");
            return true;
        }
        npc.getOrAddTrait(Cit2AiTrait.class);
        plugin.saveBinding(plugin.bindings().getOrCreate(npc.getUniqueId(), npc.getName()));
        sender.sendMessage("Attached cit2ai to " + npc.getName() + ". Assign a personality with /cit2ai assign <name>.");
        return true;
    }

    private boolean detach(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.assign")) {
            sender.sendMessage("You cannot detach the cit2ai trait.");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = resolveNpc(sender, args.length >= 2 ? args[1] : null);
        if (npc == null) {
            sender.sendMessage("Select an NPC, or pass an NPC id or name.");
            return true;
        }
        plugin.conversations().endSessionsForNpc(npc.getUniqueId());
        npc.removeTrait(Cit2AiTrait.class);
        plugin.deleteBinding(npc.getUniqueId());
        sender.sendMessage("Detached cit2ai from " + npc.getName() + ".");
        return true;
    }

    private boolean reload(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("avatar")) {
            return new AvatarCommand(plugin).handle(sender, new String[]{"avatar", "reload"});
        }
        if (!sender.hasPermission("cit2ai.admin.reload")) {
            sender.sendMessage("You cannot reload cit2ai.");
            return true;
        }
        plugin.reloadPlugin();
        sender.sendMessage("Reloaded cit2ai config and personality files. NPC bindings reload from SQL.");
        return true;
    }

    private boolean list(CommandSender sender) {
        if (!sender.hasPermission("cit2ai.admin.inspect")) {
            sender.sendMessage("You cannot list cit2ai NPCs.");
            return true;
        }
        List<String> lines = new ArrayList<>();
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!npc.hasTrait(Cit2AiTrait.class)) {
                continue;
            }
            String personality = plugin.profileFor(npc).personalityName();
            lines.add(npc.getId() + " " + npc.getName() + " [" + (personality.isBlank() ? "unassigned" : personality) + "]");
        }
        sender.sendMessage(lines.isEmpty() ? "No cit2ai NPCs." : String.join("\n", lines));
        return true;
    }

    private boolean inspect(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.inspect")) {
            sender.sendMessage("You cannot inspect cit2ai NPCs.");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = resolveNpc(sender, args.length >= 2 ? args[1] : null);
        if (npc == null) {
            sender.sendMessage("Select an NPC, or pass an NPC id or name.");
            return true;
        }
        var profile = plugin.profileFor(npc);
        UUID npcId = npc.getUniqueId();
        String npcName = npc.getName();
        UUID playerId = null;
        if (args.length >= 3) {
            Player player = Bukkit.getPlayerExact(args[2]);
            playerId = player != null ? player.getUniqueId() : parseUuid(args[2]);
            if (playerId == null) {
                sender.sendMessage("Unknown player.");
                return true;
            }
        }
        UUID resolvedPlayer = playerId;
        plugin.replyAsync(sender, () -> {
            StringBuilder out = new StringBuilder();
            out.append("NPC ").append(npcName).append(" (").append(npcId).append(")\n");
            out.append("Personality: ").append(profile.personalityName().isBlank() ? "unassigned" : profile.personalityName()).append("\n");
            out.append("Waypoints: ").append(profile.waypoints().isEmpty() ? "none" : String.join(", ", profile.waypoints().keySet())).append("\n");
            out.append("World facts: ").append(plugin.memory().listWorldFacts(npcId).size());
            var binding = plugin.bindings().find(npcId).orElse(null);
            if (binding != null && !binding.delayMessages().isEmpty()) {
                out.append("\nDelay messages: NPC override");
            }
            if (resolvedPlayer != null) {
                out.append("\nTurns: ").append(plugin.memory().turnCount(npcId, resolvedPlayer));
                plugin.memory().relationshipNote(npcId, resolvedPlayer)
                        .ifPresent(note -> out.append("\nRelationship: ").append(note));
                for (MemoryRecord record : plugin.memory().listPlayerMemories(npcId, resolvedPlayer)) {
                    out.append("\n- ").append(record.content());
                }
            }
            return out.toString();
        });
        return true;
    }

    private boolean memory(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.memory")) {
            sender.sendMessage("You cannot manage memories.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("Usage: /cit2ai memory <list|clear> ...");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            NPC npc = resolveNpc(sender, args.length >= 3 ? args[2] : null);
            if (npc == null) {
                sender.sendMessage("Select an NPC, or pass an NPC id or name.");
                return true;
            }
            UUID npcId = npc.getUniqueId();
            String npcName = npc.getName();
            UUID playerId = null;
            if (args.length >= 4) {
                Player player = Bukkit.getPlayerExact(args[3]);
                playerId = player != null ? player.getUniqueId() : parseUuid(args[3]);
                if (playerId == null) {
                    sender.sendMessage("Unknown player.");
                    return true;
                }
            }
            UUID resolvedPlayer = playerId;
            plugin.replyAsync(sender, () -> {
                StringBuilder out = new StringBuilder("World facts for ").append(npcName).append(":");
                for (MemoryRecord record : plugin.memory().listWorldFacts(npcId)) {
                    out.append("\n- ").append(record.content());
                }
                if (resolvedPlayer != null) {
                    out.append("\nPlayer memories:");
                    for (MemoryRecord record : plugin.memory().listPlayerMemories(npcId, resolvedPlayer)) {
                        out.append("\n- ").append(record.content());
                    }
                    out.append("\nRecent turns:");
                    for (ChatTurn turn : plugin.memory().recentTurns(npcId, resolvedPlayer, 8)) {
                        out.append("\n").append(turn.role()).append(": ").append(turn.content());
                    }
                }
                return out.toString();
            });
            return true;
        }
        if (action.equals("clear") && args.length >= 4) {
            if (args[2].equalsIgnoreCase("player")) {
                Player player = Bukkit.getPlayerExact(args[3]);
                UUID playerId = player != null ? player.getUniqueId() : parseUuid(args[3]);
                if (playerId == null) {
                    sender.sendMessage("Unknown player.");
                    return true;
                }
                String label = args[3];
                plugin.replyAsync(sender, () -> {
                    plugin.memory().clearPlayer(playerId);
                    return "Cleared memories for player " + label + ".";
                });
                return true;
            }
            if (args[2].equalsIgnoreCase("npc")) {
                NPC npc = resolveNpc(sender, args[3]);
                if (npc == null) {
                    sender.sendMessage("Unknown NPC.");
                    return true;
                }
                UUID npcId = npc.getUniqueId();
                String npcName = npc.getName();
                plugin.replyAsync(sender, () -> {
                    plugin.memory().clearNpc(npcId);
                    return "Cleared memories for NPC " + npcName + ".";
                });
                return true;
            }
        }
        sender.sendMessage("Usage: /cit2ai memory list [npc] [player] | /cit2ai memory clear player <player> | /cit2ai memory clear npc <npc>");
        return true;
    }

    private boolean status(CommandSender sender) {
        if (!sender.hasPermission("cit2ai.admin.inspect")) {
            sender.sendMessage("You cannot view cit2ai status.");
            return true;
        }
        sender.sendMessage("Ollama: " + plugin.settings().ollamaBaseUrl()
                + " chat=" + plugin.brain().chatModel()
                + " embed=" + plugin.brain().embeddingModel());
        sender.sendMessage("Reachable: " + plugin.brain().isReachable()
                + " busy=" + plugin.brain().isBusy()
                + " queued=" + plugin.brain().queuedGenerations());
        sender.sendMessage("Active conversations: " + plugin.sessions().activeSessions().size());
        sender.sendMessage("Personalities: " + plugin.personalities().names().size());
        sender.sendMessage("Storage: " + (plugin.storageReady() ? plugin.settings().database().describe() : "starting"));
        return true;
    }

    private boolean persona(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("Usage: /cit2ai persona <trust|verify> [name|all]");
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("verify")) {
            if (!sender.hasPermission("cit2ai.admin.inspect") && !sender.hasPermission("cit2ai.admin.trust")) {
                sender.sendMessage("You cannot verify personalities.");
                return true;
            }
            var statuses = plugin.personalities().verify();
            if (statuses.isEmpty()) {
                sender.sendMessage("No personality files found.");
                return true;
            }
            for (var status : statuses) {
                sender.sendMessage(status.line());
            }
            return true;
        }
        if (action.equals("trust")) {
            if (!sender.hasPermission("cit2ai.admin.trust")) {
                sender.sendMessage("You cannot trust personality files.");
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage("Usage: /cit2ai persona trust <name|all>");
                return true;
            }
            List<String> trusted = plugin.trustPersonas(args[2]);
            if (trusted.isEmpty()) {
                sender.sendMessage("No personality files were trusted. Validation may have refused them.");
                return true;
            }
            sender.sendMessage("Trusted personalities: " + String.join(", ", trusted));
            return true;
        }
        sender.sendMessage("Usage: /cit2ai persona <trust|verify> [name|all]");
        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("/cit2ai create <npcName> <personality> [type]");
        sender.sendMessage("/cit2ai assign <personality> [npc]");
        sender.sendMessage("/cit2ai personality <personality> [npc]");
        sender.sendMessage("/cit2ai personalities");
        sender.sendMessage("/cit2ai attach|detach [npc]");
        sender.sendMessage("/cit2ai reload");
        sender.sendMessage("/cit2ai list|inspect|status");
        sender.sendMessage("/cit2ai memory list [npc] [player]");
        sender.sendMessage("/cit2ai memory clear player <player>");
        sender.sendMessage("/cit2ai memory clear npc <npc>");
        sender.sendMessage("/cit2ai avatar help");
        sender.sendMessage("/cit2ai avatar give | take <item|slot|all> | inventory");
        sender.sendMessage("/cit2ai avatar equip <item|slot> [slot] | unequip <slot>");
        sender.sendMessage("/cit2ai companion help");
        sender.sendMessage("/cit2ai delaymsg [npc]");
        sender.sendMessage("/cit2ai delaymsg <npc> <message>");
        sender.sendMessage("/cit2ai delaymsg <npc> add [considering|thinking|fallback] <message>");
        sender.sendMessage("/cit2ai delaymsg <npc> clear [considering|thinking|fallback]");
        sender.sendMessage("/cit2ai persona trust <name|all>");
        sender.sendMessage("/cit2ai persona verify");
        sender.sendMessage("/talk [message]");
        sender.sendMessage("/ask [message]");
    }

    private boolean delayMsg(CommandSender sender, String[] args) {
        if (!sender.hasPermission("cit2ai.admin.assign")) {
            sender.sendMessage("You cannot change NPC delay messages.");
            return true;
        }
        if (!plugin.requireStorage(sender)) {
            return true;
        }
        NPC npc = resolveNpc(sender, args.length >= 2 ? args[1] : null);
        if (npc == null) {
            sender.sendMessage("Usage: /cit2ai delaymsg <npc> [considering|thinking|fallback|add|clear] [message]");
            return true;
        }
        NpcBinding binding = plugin.bindings().getOrCreate(npc.getUniqueId(), npc.getName());
        if (args.length < 3) {
            sendDelayMessages(sender, npc, binding);
            return true;
        }
        String action = args[2];
        if (action.equalsIgnoreCase("clear")) {
            if (args.length >= 4 && isDelayKind(args[3])) {
                binding.setDelayMessages(binding.delayMessages().clear(DelayMessageSet.Kind.parse(args[3])));
            } else {
                binding.setDelayMessages(DelayMessageSet.empty());
            }
            plugin.saveBinding(binding);
            sender.sendMessage("Cleared delay message overrides for " + npc.getName() + ".");
            return true;
        }
        DelayMessageSet.Kind kind = DelayMessageSet.Kind.CONSIDERING;
        int messageStart = 2;
        boolean append = false;
        if (action.equalsIgnoreCase("add")) {
            append = true;
            messageStart = 3;
            if (args.length >= 4 && isDelayKind(args[3])) {
                kind = DelayMessageSet.Kind.parse(args[3]);
                messageStart = 4;
            }
        } else if (isDelayKind(action)) {
            kind = DelayMessageSet.Kind.parse(action);
            messageStart = 3;
        }
        if (args.length <= messageStart) {
            sender.sendMessage("Provide a delay message, or use clear.");
            return true;
        }
        String message = String.join(" ", java.util.Arrays.copyOfRange(args, messageStart, args.length)).trim();
        if (message.isBlank()) {
            sender.sendMessage("Provide a delay message, or use clear.");
            return true;
        }
        message = plugin.promptGuard().sanitizePlayerFacing(message, "delaymsg");
        DelayMessageSet updated = append
                ? binding.delayMessages().append(kind, message)
                : binding.delayMessages().replace(kind, List.of(message));
        binding.setDelayMessages(updated);
        plugin.saveBinding(binding);
        sender.sendMessage("Saved " + kind.name().toLowerCase(Locale.ROOT) + " delay message for " + npc.getName() + ".");
        return true;
    }

    private void sendDelayMessages(CommandSender sender, NPC npc, NpcBinding binding) {
        var resolved = plugin.profileFor(npc).delayMessages();
        sender.sendMessage("Delay messages for " + npc.getName() + ":");
        sender.sendMessage("NPC considering: " + formatLines(binding.delayMessages().considering()));
        sender.sendMessage("NPC thinking: " + formatLines(binding.delayMessages().thinking()));
        sender.sendMessage("NPC fallback: " + formatLines(binding.delayMessages().fallback()));
        sender.sendMessage("Resolved considering: " + formatLines(resolved.considering()));
        sender.sendMessage("Resolved thinking: " + formatLines(resolved.thinking()));
        sender.sendMessage("Resolved fallback: " + formatLines(resolved.fallback()));
    }

    private static boolean isDelayKind(String raw) {
        return DelayMessageSet.Kind.CONSIDERING.matches(raw)
                || DelayMessageSet.Kind.THINKING.matches(raw)
                || DelayMessageSet.Kind.FALLBACK.matches(raw);
    }

    private static String formatLines(List<String> lines) {
        return lines == null || lines.isEmpty() ? "(inherit)" : String.join(" | ", lines);
    }

    private NPC resolveNpc(CommandSender sender, String token) {
        if (token != null && !token.isBlank()) {
            try {
                int id = Integer.parseInt(token);
                NPC byId = CitizensAPI.getNPCRegistry().getById(id);
                if (byId != null) {
                    return byId;
                }
            } catch (NumberFormatException ignored) {
            }
            UUID uuid = parseUuid(token);
            if (uuid != null) {
                NPC byUuid = CitizensAPI.getNPCRegistry().getByUniqueId(uuid);
                if (byUuid != null) {
                    return byUuid;
                }
            }
            for (NPC npc : CitizensAPI.getNPCRegistry()) {
                if (npc.getName().equalsIgnoreCase(token)) {
                    return npc;
                }
            }
        }
        if (sender instanceof Player player) {
            NPC selected = CitizensAPI.getDefaultNPCSelector().getSelected(player);
            if (selected != null) {
                return selected;
            }
            return plugin.conversations().findNearby(player);
        }
        return null;
    }

    private static boolean hasAnyAdminChild(CommandSender sender) {
        return sender.hasPermission("cit2ai.admin.create")
                || sender.hasPermission("cit2ai.admin.assign")
                || sender.hasPermission("cit2ai.admin.reload")
                || sender.hasPermission("cit2ai.admin.memory")
                || sender.hasPermission("cit2ai.admin.inspect")
                || sender.hasPermission("cit2ai.admin.avatar")
                || sender.hasPermission("cit2ai.admin.trust")
                || sender.hasPermission("cit2ai.admin.notify");
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) {
            return prefix(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("avatar")) {
            return new AvatarCommand(plugin).complete(args);
        }
        if (sub.equals("companion")) {
            return new CompanionCommand(plugin).complete(args);
        }
        if (args.length == 2 && (sub.equals("assign") || sub.equals("personality"))) {
            return prefix(plugin.personalities().names(), args[1]);
        }
        if (args.length == 3 && sub.equals("create")) {
            return prefix(plugin.personalities().names(), args[2]);
        }
        if (args.length == 4 && sub.equals("create")) {
            return prefix(Arrays.stream(EntityType.values()).map(type -> type.name().toLowerCase(Locale.ROOT)).toList(), args[3]);
        }
        if (args.length == 2 && List.of("attach", "detach", "inspect", "delaymsg").contains(sub)) {
            return prefix(npcNames(), args[1]);
        }
        if (args.length == 3 && sub.equals("delaymsg")) {
            return prefix(List.of("add", "clear", "considering", "thinking", "fallback"), args[2]);
        }
        if (args.length == 4 && sub.equals("delaymsg") && (args[2].equalsIgnoreCase("add") || args[2].equalsIgnoreCase("clear"))) {
            return prefix(List.of("considering", "thinking", "fallback"), args[3]);
        }
        if (args.length == 3 && (sub.equals("assign") || sub.equals("personality") || sub.equals("inspect"))) {
            return prefix(npcNames(), args[2]);
        }
        if (args.length == 2 && sub.equals("memory")) {
            return prefix(List.of("list", "clear"), args[1]);
        }
        if (args.length == 2 && sub.equals("reload")) {
            return prefix(List.of("avatar"), args[1]);
        }
        if (args.length == 2 && sub.equals("persona")) {
            return prefix(List.of("trust", "verify"), args[1]);
        }
        if (args.length == 3 && sub.equals("persona") && args[1].equalsIgnoreCase("trust")) {
            List<String> names = new ArrayList<>(plugin.personalities().names());
            names.add("all");
            return prefix(names, args[2]);
        }
        if (args.length == 3 && sub.equals("memory") && args[1].equalsIgnoreCase("clear")) {
            return prefix(List.of("player", "npc"), args[2]);
        }
        if (args.length == 3 && sub.equals("memory") && args[1].equalsIgnoreCase("list")) {
            return prefix(npcNames(), args[2]);
        }
        return List.of();
    }

    private List<String> npcNames() {
        List<String> names = new ArrayList<>();
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            names.add(npc.getName());
            names.add(Integer.toString(npc.getId()));
        }
        return names;
    }

    private static List<String> prefix(List<String> options, String token) {
        String lower = token.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .collect(Collectors.toList());
    }
}
