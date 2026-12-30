package net.cit2ai.conversation;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.action.ActionParser;
import net.cit2ai.action.ActionValidator;
import net.cit2ai.api.ActionRequest;
import net.cit2ai.api.BrainRequest;
import net.cit2ai.api.BrainResponse;
import net.cit2ai.api.ChatTurn;
import net.cit2ai.api.MemoryRecord;
import net.cit2ai.api.ValidatedAction;
import net.cit2ai.citizens.Cit2AiTrait;
import net.cit2ai.personality.NpcProfile;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class ConversationService {
    private final Cit2AiPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public ConversationService(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    public void startFromClick(Player player, NPC npc) {
        if (!player.hasPermission("cit2ai.talk")) {
            return;
        }
        if (!npc.hasTrait(Cit2AiTrait.class) || npc.hasTrait(net.cit2ai.citizens.AvatarTrait.class)) {
            return;
        }
        if (!plugin.storageReady()) {
            player.sendMessage("The NPCs are still getting ready. Try again in a moment.");
            return;
        }
        startSession(player, npc, true);
    }

    public boolean startSession(Player player, NPC npc, boolean greet) {
        ConversationRegistry.StartResult result = plugin.sessions().start(player.getUniqueId(), npc.getUniqueId());
        if (result == ConversationRegistry.StartResult.NPC_BUSY) {
            player.sendMessage(render(plugin.settings().npcBusy(), npc.getName()));
            return false;
        }
        plugin.motion().beginConversation(npc, player);
        if (result == ConversationRegistry.StartResult.STARTED || result == ConversationRegistry.StartResult.SWITCHED) {
            player.sendMessage(render(plugin.settings().sessionStarted(), displayName(npc)));
            if (greet) {
                handlePlayerMessage(player, "Hello.");
            }
        }
        return true;
    }

    public void handleTalkCommand(Player player, String message) {
        Optional<ConversationSession> session = plugin.sessions().session(player.getUniqueId());
        NPC npc;
        if (session.isPresent()) {
            npc = CitizensAPI.getNPCRegistry().getByUniqueId(session.get().npcId());
        } else {
            npc = findNearby(player);
        }
        if (npc == null || !npc.hasTrait(Cit2AiTrait.class)) {
            player.sendMessage(miniMessage.deserialize(plugin.settings().noNpc()));
            return;
        }
        if (!startSession(player, npc, message == null || message.isBlank())) {
            return;
        }
        if (message != null && !message.isBlank()) {
            handlePlayerMessage(player, message);
        }
    }

    public void handlePlayerMessage(Player player, String message) {
        Optional<ConversationSession> maybeSession = plugin.sessions().session(player.getUniqueId());
        if (maybeSession.isEmpty()) {
            return;
        }
        ConversationSession session = maybeSession.get();
        NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(session.npcId());
        if (npc == null || !npc.isSpawned() || !npc.hasTrait(Cit2AiTrait.class)) {
            endSession(player.getUniqueId(), true);
            return;
        }
        if (!nearby(player, npc)) {
            player.sendMessage(render(plugin.settings().tooFar(), displayName(npc)));
            endSession(player.getUniqueId(), true);
            return;
        }
        if (!plugin.storageReady()) {
            player.sendMessage(render(plugin.settings().thinking(), displayName(npc)));
            session.setGenerating(false);
            return;
        }
        plugin.sessions().touch(player.getUniqueId());
        plugin.motion().keepFacing(npc, player);
        session.setGenerating(true);
        player.sendMessage(render(plugin.settings().thinking(), displayName(npc)));

        NpcProfile profile = plugin.profileFor(npc);
        UUID npcId = npc.getUniqueId();
        UUID playerId = player.getUniqueId();
        String playerName = player.getName();
        String npcName = displayName(npc);

        plugin.brain().embed(message).thenCompose(embedding -> plugin.storageCall(() -> {
            List<MemoryRecord> memories = plugin.memory().retrieveRelevant(
                    npcId,
                    playerId,
                    embedding,
                    plugin.settings().maxRetrievedMemories(),
                    plugin.settings().memorySimilarityThreshold()
            );
            List<ChatTurn> history = plugin.memory().recentTurns(npcId, playerId, plugin.settings().maxHistoryTurns());
            String relationship = plugin.memory().relationshipNote(npcId, playerId)
                    .or(() -> plugin.memory().summary(npcId, playerId))
                    .orElse("");
            plugin.memory().appendTurn(npcId, playerId, "user", message);
            return new BrainRequest(
                    npcId,
                    playerId,
                    playerName,
                    npcName,
                    message,
                    profile.composedSystemPrompt(),
                    history,
                    memories,
                    relationship
            );
        })).thenCompose(plugin.brain()::complete).whenComplete((response, error) -> {
            BrainResponse brainResponse = error != null || response == null
                    ? BrainResponse.fallback("Give me a moment, I lost my train of thought.", "error")
                    : response;
            Bukkit.getScheduler().runTask(plugin, () -> {
                session.setGenerating(false);
                Player online = Bukkit.getPlayer(playerId);
                NPC current = CitizensAPI.getNPCRegistry().getByUniqueId(npcId);
                if (online == null || current == null) {
                    return;
                }
                ActionRequest parsed = new ActionRequest(
                        brainResponse.say(),
                        brainResponse.action(),
                        brainResponse.target(),
                        brainResponse.memory(),
                        !brainResponse.fallback(),
                        brainResponse.say()
                );
                ValidatedAction validated = ActionValidator.validate(parsed, plugin.profileFor(current));
                deliver(online, current, validated.say());
                plugin.storageRunLogged(
                        "save assistant turn for " + npcId,
                        () -> plugin.memory().appendTurn(npcId, playerId, "assistant", validated.say())
                );
                persistMemory(npcId, playerId, validated);
                plugin.actions().execute(npcId, playerId, validated);
                plugin.sessions().touch(playerId);
            });
        });
    }

    public void tick() {
        for (ConversationSession expired : plugin.sessions().expireStale()) {
            Player player = Bukkit.getPlayer(expired.playerId());
            NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(expired.npcId());
            if (player != null) {
                player.sendMessage(render(plugin.settings().sessionEnded(), npc == null ? "NPC" : displayName(npc)));
            }
            if (npc != null) {
                plugin.motion().endConversation(npc);
            }
        }
        for (ConversationSession session : plugin.sessions().activeSessions()) {
            Player player = Bukkit.getPlayer(session.playerId());
            NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(session.npcId());
            if (player == null || npc == null || !npc.isSpawned() || !nearby(player, npc)) {
                endSession(session.playerId(), true);
                continue;
            }
            plugin.motion().keepFacing(npc, player);
        }
        plugin.motion().tickFollows();
    }

    public void endSession(UUID playerId, boolean notify) {
        plugin.sessions().end(playerId).ifPresent(session -> {
            Player player = Bukkit.getPlayer(playerId);
            NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(session.npcId());
            if (notify && player != null) {
                player.sendMessage(render(plugin.settings().sessionEnded(), npc == null ? "NPC" : displayName(npc)));
            }
            if (npc != null) {
                plugin.motion().endConversation(npc);
            }
        });
    }

    public void endSessionsForNpc(UUID npcId) {
        for (ConversationSession session : plugin.sessions().activeSessions()) {
            if (session.npcId().equals(npcId)) {
                endSession(session.playerId(), true);
            }
        }
    }

    public NPC findNearby(Player player) {
        NPC closest = null;
        double best = plugin.settings().maxDistance();
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!npc.isSpawned() || !npc.hasTrait(Cit2AiTrait.class) || npc.getEntity() == null) {
                continue;
            }
            if (npc.hasTrait(net.cit2ai.citizens.AvatarTrait.class)) {
                continue;
            }
            if (npc.getEntity().getWorld() != player.getWorld()) {
                continue;
            }
            double distance = npc.getEntity().getLocation().distance(player.getLocation());
            if (distance <= best) {
                best = distance;
                closest = npc;
            }
        }
        return closest;
    }

    private void persistMemory(UUID npcId, UUID playerId, ValidatedAction action) {
        if (action.memory() == null) {
            return;
        }
        if (action.memory().hasPlayerNote()) {
            String note = action.memory().playerNote();
            plugin.brain().embed(note).thenAccept(embedding ->
                    plugin.storageRunLogged(
                            "save player memory for " + npcId,
                            () -> plugin.memory().savePlayerMemory(npcId, playerId, note, embedding)
                    ));
        }
        if (action.memory().hasWorldFact()) {
            String fact = action.memory().worldFact();
            plugin.brain().embed(fact).thenAccept(embedding ->
                    plugin.storageRunLogged(
                            "save world fact for " + npcId,
                            () -> plugin.memory().saveWorldFact(npcId, fact, embedding)
                    ));
        }
    }

    private void deliver(Player player, NPC npc, String say) {
        Component line = Component.text(displayName(npc) + ": " + say);
        player.sendMessage(line);
        if (plugin.settings().bystandersHear() && npc.getEntity() != null) {
            for (Player other : npc.getEntity().getWorld().getPlayers()) {
                if (other.getUniqueId().equals(player.getUniqueId())) {
                    continue;
                }
                if (other.getLocation().distance(npc.getEntity().getLocation()) <= plugin.settings().maxDistance()) {
                    other.sendMessage(line);
                }
            }
        }
    }

    private boolean nearby(Player player, NPC npc) {
        if (npc.getEntity() == null || player.getWorld() != npc.getEntity().getWorld()) {
            return false;
        }
        return player.getLocation().distance(npc.getEntity().getLocation()) <= plugin.settings().maxDistance();
    }

    private String displayName(NPC npc) {
        return plugin.profileFor(npc).displayName();
    }

    private Component render(String template, String npcName) {
        return miniMessage.deserialize(template.replace("{npc}", npcName));
    }

    public static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
