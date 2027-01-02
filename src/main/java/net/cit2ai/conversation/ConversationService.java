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
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.PromptGuardSettings;
import net.cit2ai.safety.ScanMode;
import net.cit2ai.safety.ScanResult;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class ConversationService {
    private final Cit2AiPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Map<UUID, ReplyDelayWatch> delayWatches = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastConsidering = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastThinking = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastFallback = new ConcurrentHashMap<>();
    private final Map<UUID, Long> activeRequestIds = new ConcurrentHashMap<>();
    private final AtomicLong requestIds = new AtomicLong();

    public ConversationService(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    public void startFromClick(Player player, NPC npc) {
        if (!player.hasPermission("cit2ai.talk")) {
            return;
        }
        if (!npc.hasTrait(Cit2AiTrait.class) || npc.hasTrait(net.cit2ai.citizens.AvatarTrait.class)
                || npc.hasTrait(net.cit2ai.citizens.CompanionTrait.class)) {
            return;
        }
        if (!plugin.storageReady()) {
            player.sendMessage("The NPCs are still getting ready. Try again in a moment.");
            return;
        }
        plugin.warmupIfConfigured();
        startSession(player, npc, true);
    }

    public boolean startSession(Player player, NPC npc, boolean greet) {
        ConversationRegistry.StartResult result = plugin.sessions().start(player.getUniqueId(), npc.getUniqueId());
        if (result == ConversationRegistry.StartResult.NPC_BUSY) {
            player.sendMessage(render(plugin.settings().npcBusy(), npc.getName()));
            return false;
        }
        plugin.motion().beginConversation(npc, player);
        if (result == ConversationRegistry.StartResult.SWITCHED) {
            cancelDelayWatch(player.getUniqueId());
        }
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
        plugin.warmupIfConfigured();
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
        if (session.generating()) {
            player.sendMessage(miniMessage.deserialize(plugin.settings().cooldown()));
            return;
        }
        plugin.sessions().touch(player.getUniqueId());
        plugin.motion().keepFacing(npc, player);
        session.setGenerating(true);
        plugin.brain().modelLoad().refreshIfStale();
        plugin.warmupIfConfigured();

        NpcProfile profile = plugin.profileFor(npc);
        if (plugin.personalities().isBlocked(profile.personalityName())
                && plugin.promptGuardSettings().blockedPersonaMode() == PromptGuardSettings.BlockedPersonaMode.SILENT) {
            session.setGenerating(false);
            return;
        }

        PromptGuard guard = plugin.promptGuard();
        ScanResult playerScan = guard.scan(message, ScanMode.PLAYER, "player-chat");
        String safeMessage = playerScan.text();
        if (safeMessage.isBlank()) {
            session.setGenerating(false);
            return;
        }

        UUID npcId = npc.getUniqueId();
        UUID playerId = player.getUniqueId();
        String playerName = player.getName();
        String npcName = displayName(npc);
        long requestId = requestIds.incrementAndGet();
        activeRequestIds.put(playerId, requestId);
        startDelayWatch(player, npc, profile, playerName, requestId);

        plugin.brain().embed(safeMessage).thenCompose(embedding -> plugin.storageCall(() -> {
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
            plugin.memory().appendTurn(npcId, playerId, "user", safeMessage);
            return new BrainRequest(
                    npcId,
                    playerId,
                    playerName,
                    npcName,
                    safeMessage,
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
                if (!isActiveRequest(playerId, npcId, requestId)) {
                    return;
                }
                completeDelayWatch(playerId);
                session.setGenerating(false);
                Player online = Bukkit.getPlayer(playerId);
                NPC current = CitizensAPI.getNPCRegistry().getByUniqueId(npcId);
                if (online == null || current == null) {
                    return;
                }
                if (brainResponse.fallback() && !"cooldown".equals(brainResponse.fallbackReason())) {
                    deliverFallback(online, current, plugin.profileFor(current), playerName);
                    plugin.sessions().touch(playerId);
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
                deliver(online, current, plugin.promptGuard().filterOutput(validated.say()));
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
        warmupNearby();
    }

    public void endSession(UUID playerId, boolean notify) {
        cancelDelayWatch(playerId);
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
            if (npc.hasTrait(net.cit2ai.citizens.AvatarTrait.class)
                    || npc.hasTrait(net.cit2ai.citizens.CompanionTrait.class)) {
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

    private void startDelayWatch(Player player, NPC npc, NpcProfile profile, String playerName, long requestId) {
        UUID playerId = player.getUniqueId();
        ReplyDelayWatch watch = delayWatches.computeIfAbsent(playerId, ignored -> new ReplyDelayWatch(bukkitScheduler()));
        var delay = plugin.settings().delayFeedback();
        boolean immediate = delay.immediateWhenLikelySlow() && plugin.brain().likelySlowReply();
        UUID npcId = npc.getUniqueId();
        watch.start(immediate, delay.indicatorDelayMs(), delay.followupDelayMs(), new ReplyDelayWatch.Listener() {
            @Override
            public void showConsidering() {
                Bukkit.getScheduler().runTask(plugin, () -> showDelayLine(
                        playerId,
                        npcId,
                        requestId,
                        profile.delayMessages().considering(),
                        lastConsidering,
                        playerName
                ));
            }

            @Override
            public void showStillThinking() {
                Bukkit.getScheduler().runTask(plugin, () -> showDelayLine(
                        playerId,
                        npcId,
                        requestId,
                        profile.delayMessages().thinking(),
                        lastThinking,
                        playerName
                ));
            }
        });
    }

    private void showDelayLine(
            UUID playerId,
            UUID npcId,
            long requestId,
            List<String> lines,
            Map<UUID, String> lastLines,
            String playerName
    ) {
        if (!isActiveRequest(playerId, npcId, requestId)) {
            return;
        }
        Optional<ConversationSession> maybeSession = plugin.sessions().session(playerId);
        if (maybeSession.isEmpty() || !maybeSession.get().generating()) {
            return;
        }
        ReplyDelayWatch watch = delayWatches.get(playerId);
        if (watch == null || watch.done()) {
            return;
        }
        Player online = Bukkit.getPlayer(playerId);
        NPC current = CitizensAPI.getNPCRegistry().getByUniqueId(npcId);
        if (online == null || current == null) {
            return;
        }
        String picked = DelayMessageResolver.pick(lines, lastLines.get(playerId));
        if (picked.isBlank()) {
            return;
        }
        picked = plugin.promptGuard().sanitizePlayerFacing(picked, "delay-message");
        lastLines.put(playerId, picked);
        deliverStatus(online, current, picked, playerName);
    }

    private void deliverFallback(Player player, NPC npc, NpcProfile profile, String playerName) {
        String picked = DelayMessageResolver.pick(profile.delayMessages().fallback(), lastFallback.get(player.getUniqueId()));
        if (picked.isBlank()) {
            picked = plugin.settings().delayFeedback().serverMessages().fallback().isEmpty()
                    ? "{name} pauses, then cannot find the words. Try again in a moment."
                    : plugin.settings().delayFeedback().serverMessages().fallback().getFirst();
        }
        picked = plugin.promptGuard().sanitizePlayerFacing(picked, "delay-fallback");
        lastFallback.put(player.getUniqueId(), picked);
        deliverStatus(player, npc, picked, playerName);
    }

    private boolean isActiveRequest(UUID playerId, UUID npcId, long requestId) {
        Long active = activeRequestIds.get(playerId);
        if (active == null || active != requestId) {
            return false;
        }
        Optional<ConversationSession> session = plugin.sessions().session(playerId);
        return session.isPresent() && session.get().npcId().equals(npcId);
    }

    private void completeDelayWatch(UUID playerId) {
        ReplyDelayWatch watch = delayWatches.get(playerId);
        if (watch != null) {
            watch.complete();
        }
        activeRequestIds.remove(playerId);
    }

    private void cancelDelayWatch(UUID playerId) {
        ReplyDelayWatch watch = delayWatches.remove(playerId);
        if (watch != null) {
            watch.cancel();
        }
        activeRequestIds.remove(playerId);
        lastConsidering.remove(playerId);
        lastThinking.remove(playerId);
        lastFallback.remove(playerId);
    }

    private ReplyDelayWatch.Scheduler bukkitScheduler() {
        return (delayMs, task) -> {
            if (delayMs <= 0L) {
                task.run();
                return () -> {
                };
            }
            long ticks = Math.max(1L, (delayMs + 49L) / 50L);
            var scheduled = Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
            return scheduled::cancel;
        };
    }

    private void warmupNearby() {
        if (!plugin.settings().delayFeedback().warmupOnApproach()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (findNearby(player) != null) {
                plugin.warmupIfConfigured();
                return;
            }
        }
    }

    private void deliverStatus(Player player, NPC npc, String template, String playerName) {
        Component line = miniMessage.deserialize(DelayMessageResolver.render(template, displayName(npc), playerName));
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
