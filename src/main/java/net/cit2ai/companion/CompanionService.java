package net.cit2ai.companion;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.avatar.AvatarChatAddressing;
import net.cit2ai.avatar.AvatarChunkTickets;
import net.cit2ai.avatar.AvatarInventoryService;
import net.cit2ai.avatar.AvatarInventorySettings;
import net.cit2ai.avatar.InventoryHost;
import net.cit2ai.avatar.NpcFollowRuntime;
import net.cit2ai.avatar.WorldGuardGuard;
import net.cit2ai.citizens.CompanionTrait;
import net.cit2ai.companion.mind.CompanionMindService;
import net.cit2ai.companion.mind.CompanionMindSettings;
import net.cit2ai.companion.mind.CompanionMindStore;
import net.cit2ai.config.PluginSettings;
import net.cit2ai.ollama.OllamaClient;
import net.cit2ai.personality.Personality;
import net.cit2ai.safety.ScanMode;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.DespawnReason;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class CompanionService {
    private final Cit2AiPlugin plugin;
    private final WorldGuardGuard worldGuard;
    private CompanionSettings settings;
    private CompanionStore store;
    private CompanionMindService mind;
    private CompanionMindSettings mindSettings;
    private DatabasePoolHolder poolHolder;
    private final Map<UUID, PendingConfirm> pendingConfirm = new ConcurrentHashMap<>();
    private final Map<UUID, LiveCompanion> live = new ConcurrentHashMap<>();
    private final Map<UUID, CompanionRecord> saved = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicLong> ownerEpoch = new ConcurrentHashMap<>();
    private final AtomicBoolean cacheReady = new AtomicBoolean(false);
    private final AtomicBoolean cacheFailed = new AtomicBoolean(false);
    private OllamaClient overrideClient;

    public CompanionService(Cit2AiPlugin plugin, CompanionSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.worldGuard = new WorldGuardGuard(plugin.getLogger());
        refreshClient();
    }

    public void attachStore(CompanionStore store, net.cit2ai.storage.DatabasePool pool) {
        this.store = store;
        this.poolHolder = new DatabasePoolHolder(pool);
        this.mindSettings = CompanionMindSettings.from(plugin.getConfig(), settings, plugin.settings());
        this.mind = new CompanionMindService(
                new CompanionMindStore(pool),
                mindSettings,
                mindChatClient(),
                mindEmbedClient(),
                plugin.promptGuard(),
                plugin.getLogger()
        );
    }

    public void reload(CompanionSettings settings) {
        this.settings = settings;
        this.mindSettings = CompanionMindSettings.from(plugin.getConfig(), settings, plugin.settings());
        refreshClient();
        if (mind != null) {
            mind.reload(mindSettings, mindChatClient(), mindEmbedClient());
            String personalityName = settings.personality();
            String personalityRaw = personalityRaw();
            for (LiveCompanion companion : live.values()) {
                UUID companionId = companion.record.companionId();
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                        mind.ensurePersonality(companionId, personalityName, personalityRaw));
            }
        }
        for (LiveCompanion companion : live.values()) {
            companion.follow.reload(followTuning());
            companion.inventory.reload(AvatarInventorySettings.from(plugin.getConfig()));
        }
    }

    public CompanionSettings settings() {
        return settings;
    }

    public void restoreOnline() {
        if (!settings.enabled() || store == null) {
            cacheReady.set(true);
            return;
        }
        plugin.storageCall(store::loadAll).whenComplete((records, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null || records == null) {
                cacheFailed.set(true);
                plugin.getLogger().warning("Unable to load companions: " + (error == null ? "empty result" : error.getMessage()));
                Bukkit.getScheduler().runTaskLater(plugin, this::restoreOnline, 100L);
                return;
            }
            cacheFailed.set(false);
            saved.clear();
            for (CompanionRecord record : records) {
                saved.put(record.companionId(), record);
            }
            cacheReady.set(true);
            for (CompanionRecord record : records) {
                Player owner = Bukkit.getPlayer(record.ownerId());
                if (owner != null && owner.isOnline()) {
                    restoreForOwner(owner, record, epochOf(record.ownerId()));
                } else if (record.parked() && record.spawned()) {
                    spawnParked(record);
                }
            }
        }));
    }

    public String summon(Player owner, String requestedName) {
        if (!settings.enabled()) {
            return "Companions are disabled.";
        }
        if (owner == null || !owner.isOnline()) {
            return "Only an online player can summon a companion.";
        }
        if (!plugin.storageReady() || store == null || !cacheReady.get()) {
            return cacheFailed.get()
                    ? "Companion storage could not be read. Try again in a moment."
                    : "cit2ai storage is still starting. Try again in a moment.";
        }
        List<CompanionRecord> owned = ownedRecords(owner.getUniqueId());
        CompanionRecord despawned = firstDespawned(owned);
        if (despawned != null && !CompanionLifecycle.canSummon(owned.size(), settings.maxPerPlayer())) {
            return respawnExisting(owner, despawned);
        }
        if (!CompanionLifecycle.canSummon(owned.size(), settings.maxPerPlayer())) {
            LiveCompanion existing = nearestOwned(owner);
            if (existing != null && existing.spawned()) {
                return existing.record.name() + " is already with you.";
            }
            if (!owned.isEmpty()) {
                return respawnExisting(owner, owned.getFirst());
            }
            return "You already have the maximum number of companions.";
        }
        String name = CompanionNames.normalize(requestedName, settings.defaultName());
        String rejected = CompanionNames.rejectReason(name, avatarName());
        if (rejected != null) {
            return rejected;
        }
        Location stand = standBeside(owner);
        if (!worldGuard.allowed(stand)) {
            return "WorldGuard blocked the companion from entering that location.";
        }
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, name);
        npc.getOrAddTrait(CompanionTrait.class);
        applySafety(npc);
        CompanionRecord record = new CompanionRecord(
                UUID.randomUUID(),
                owner.getUniqueId(),
                npc.getUniqueId(),
                npc.getId(),
                name,
                stand.getWorld().getName(),
                stand.getX(),
                stand.getY(),
                stand.getZ(),
                stand.getYaw(),
                stand.getPitch(),
                true,
                false,
                System.currentTimeMillis()
        );
        LiveCompanion companion = createLive(record);
        live.put(record.companionId(), companion);
        saved.put(record.companionId(), record);
        spawnNpc(npc, stand);
        companion.follow.start(npc);
        persist(companion);
        return name + " is ready to travel with you.";
    }

    public String dismiss(Player owner) {
        if (owner == null) {
            return "Only players can dismiss a companion.";
        }
        bumpEpoch(owner.getUniqueId());
        List<CompanionRecord> owned = ownedRecords(owner.getUniqueId());
        if (owned.isEmpty()) {
            return "You do not have a companion.";
        }
        for (CompanionRecord record : owned) {
            LiveCompanion companion = live.remove(record.companionId());
            saved.remove(record.companionId());
            if (companion != null) {
                companion.inventory.captureFromNpc(companion.npc());
                removeNpc(companion.npc());
                companion.tickets.releaseOwned();
            } else if (record.npcId() != null) {
                removeNpc(CitizensAPI.getNPCRegistry().getByUniqueId(record.npcId()));
            }
            UUID companionId = record.companionId();
            plugin.storageRunLogged("delete companion", () -> {
                store.delete(companionId);
                if (poolHolder != null) {
                    new CompanionInventoryStore(poolHolder.pool, companionId).delete();
                }
                if (mind != null) {
                    mind.deleteCompanion(companionId);
                }
            });
        }
        return owned.size() == 1
                ? owned.getFirst().name() + " has been dismissed."
                : "Your companions have been dismissed.";
    }

    public String rename(Player owner, String name) {
        if (owner == null) {
            return "Only players can rename a companion.";
        }
        if (name == null || name.isBlank()) {
            return "Usage: /cit2ai companion rename <name>";
        }
        LiveCompanion companion = nearestOwned(owner);
        if (companion == null) {
            return "You do not have a companion.";
        }
        String trimmed = CompanionNames.normalize(name, companion.record.name());
        String rejected = CompanionNames.rejectReason(trimmed, avatarName());
        if (rejected != null) {
            return rejected;
        }
        NPC npc = companion.npc();
        if (npc != null) {
            npc.setName(trimmed);
        }
        companion.record = companion.record.withName(trimmed);
        persist(companion);
        return "Your companion is now named " + trimmed + ".";
    }

    public String list() {
        List<CompanionRecord> records = store == null ? List.of() : store.loadAll();
        if (records.isEmpty()) {
            return "No companions.";
        }
        List<String> lines = new ArrayList<>();
        for (CompanionRecord record : records) {
            lines.add(record.name() + " owner=" + record.ownerId()
                    + " npc=" + record.npcNumericId()
                    + " spawned=" + record.spawned()
                    + " parked=" + record.parked());
        }
        return String.join("\n", lines);
    }

    public AvatarInventoryService inventoryFor(Player player) {
        LiveCompanion companion = nearestOwned(player);
        return companion == null ? null : companion.inventory;
    }

    public boolean onAddressedChat(Player player, String rawMessage) {
        if (!settings.enabled() || player == null) {
            return false;
        }
        if (!player.hasPermission("cit2ai.companion.use") && !player.hasPermission("cit2ai.companion.admin")) {
            return false;
        }
        if (AvatarChatAddressing.isServerBroadcastCommand(rawMessage)) {
            return false;
        }
        if (plugin.avatar() != null && AvatarChatAddressing.addressedToAvatar(rawMessage, plugin.avatar().spokenName())) {
            return false;
        }
        LiveCompanion companion = findAddressed(player, rawMessage);
        if (companion == null) {
            return false;
        }
        if (!canAddress(player, companion)) {
            return false;
        }
        String text = AvatarChatAddressing.stripAddress(rawMessage, companion.record.name());
        if (plugin.promptGuard() != null) {
            text = plugin.promptGuard().sanitizeUntrusted(text, ScanMode.PLAYER, "companion-chat");
        }
        AvatarInventoryService.ChatDisposition disposition = companion.inventory.considerChat(player, text, rawMessage);
        if (disposition != AvatarInventoryService.ChatDisposition.PASS) {
            return true;
        }
        converse(player, companion, text);
        return true;
    }

    public void greet(Player player, Entity clicked) {
        if (player == null || clicked == null) {
            return;
        }
        if (!player.hasPermission("cit2ai.companion.use") && !player.hasPermission("cit2ai.companion.admin")) {
            return;
        }
        NPC npc = CitizensAPI.getNPCRegistry().getNPC(clicked);
        LiveCompanion companion = liveForNpc(npc);
        if (companion == null) {
            return;
        }
        if (!canAddress(player, companion)) {
            return;
        }
        String text = "hello";
        AvatarInventoryService.ChatDisposition disposition = companion.inventory.considerChat(player, text, companion.record.name() + ", hello");
        if (disposition != AvatarInventoryService.ChatDisposition.PASS) {
            return;
        }
        converse(player, companion, text);
    }

    public boolean giveHeld(Player player, boolean sneaking, Entity clicked) {
        LiveCompanion companion = clicked == null ? nearestOwned(player) : liveForNpc(
                CitizensAPI.getNPCRegistry().isNPC(clicked) ? CitizensAPI.getNPCRegistry().getNPC(clicked) : null
        );
        if (companion == null) {
            return false;
        }
        companion.inventory.giveHeld(player, sneaking);
        return true;
    }

    public void onOwnerQuit(Player player) {
        if (player == null) {
            return;
        }
        for (LiveCompanion companion : ownedLive(player.getUniqueId())) {
            if (mind != null) {
                UUID companionId = companion.record.companionId();
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> mind.endCompanionSessions(companionId));
            }
            CompanionLifecycle.LogoutAction action = CompanionLifecycle.onLogout(
                    companion.spawned(),
                    settings.logoutBehavior()
            );
            companion.inventory.captureFromNpc(companion.npc());
            companion.inventory.persist(false);
            if (action == CompanionLifecycle.LogoutAction.DESPAWN) {
                companion.follow.stop(companion.npc());
                despawnNpc(companion.npc());
                companion.tickets.releaseOwned();
                companion.record = companion.record.withSpawned(false, false);
                persist(companion);
                live.remove(companion.record.companionId());
                continue;
            }
            if (action == CompanionLifecycle.LogoutAction.PARK) {
                companion.follow.pauseWaiting(companion.npc());
                companion.record = companion.record.withSpawned(true, true);
                persist(companion);
            }
        }
    }

    public void onOwnerJoin(Player player) {
        if (player == null || !cacheReady.get()) {
            return;
        }
        long epoch = epochOf(player.getUniqueId());
        for (CompanionRecord record : ownedRecords(player.getUniqueId())) {
            restoreForOwner(player, record, epoch);
        }
    }

    public void onOwnerWorldChange(Player player) {
        if (player == null) {
            return;
        }
        for (LiveCompanion companion : ownedLive(player.getUniqueId())) {
            if (!companion.spawned()) {
                continue;
            }
            NPC npc = companion.npc();
            if (npc != null) {
                companion.follow.catchUp(npc, player);
            }
        }
    }

    public void tick() {
        if (!settings.enabled()) {
            return;
        }
        retryParked();
        if (mind != null) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, mind::tick);
        }
        for (LiveCompanion companion : live.values()) {
            NPC npc = companion.npc();
            Player owner = Bukkit.getPlayer(companion.record.ownerId());
            if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
                if (companion.record.parked()) {
                    spawnParked(companion.record);
                    continue;
                }
                if (companion.record.spawned() && owner != null && owner.isOnline()) {
                    Location stand = standBeside(owner);
                    if (worldGuard.allowed(stand)) {
                        spawnNpc(npc == null ? recreate(companion) : npc, stand);
                    }
                }
                continue;
            }
            applySafety(npc);
            companion.tickets.update(npc.getEntity().getLocation());
            if (owner == null || !owner.isOnline()) {
                if (companion.record.parked()) {
                    companion.follow.pauseWaiting(npc);
                }
                continue;
            }
            companion.record = companion.record.withSpawned(true, false);
            companion.follow.tick(npc, owner);
        }
    }

    public void shutdown() {
        for (LiveCompanion companion : live.values()) {
            companion.inventory.captureFromNpc(companion.npc());
            companion.inventory.persist(true);
            persistNow(companion);
            companion.tickets.releaseOwned();
        }
    }

    public boolean isCompanion(NPC npc) {
        return npc != null && npc.hasTrait(CompanionTrait.class);
    }

    public boolean isCompanion(Entity entity) {
        if (entity == null || !CitizensAPI.getNPCRegistry().isNPC(entity)) {
            return false;
        }
        return isCompanion(CitizensAPI.getNPCRegistry().getNPC(entity));
    }

    public boolean isInventoryView(org.bukkit.inventory.Inventory inventory) {
        for (LiveCompanion companion : live.values()) {
            if (companion.inventory.isInventoryView(inventory)) {
                return true;
            }
        }
        return false;
    }

    public LiveCompanion liveForNpc(NPC npc) {
        if (npc == null) {
            return null;
        }
        for (LiveCompanion companion : live.values()) {
            if (npc.getUniqueId().equals(companion.record.npcId())) {
                return companion;
            }
        }
        return null;
    }

    public void applyInventory(NPC npc) {
        LiveCompanion companion = liveForNpc(npc);
        if (companion != null) {
            companion.inventory.applyToNpc(npc);
        }
    }

    public void captureInventory(NPC npc) {
        LiveCompanion companion = liveForNpc(npc);
        if (companion != null) {
            companion.inventory.captureFromNpc(npc);
            companion.inventory.persistSoon();
        }
    }

    private void restoreForOwner(Player player, CompanionRecord record, long epoch) {
        if (!settings.enabled() || player == null || !player.isOnline() || record == null || epochOf(player.getUniqueId()) != epoch) {
            return;
        }
        if (!saved.containsKey(record.companionId())) {
            return;
        }
        CompanionLifecycle.LoginAction action = CompanionLifecycle.onLogin(true, record.spawned(), record.parked());
        if (action == CompanionLifecycle.LoginAction.NONE) {
            return;
        }
        LiveCompanion companion = live.get(record.companionId());
        if (companion == null) {
            companion = createLive(record);
            live.put(record.companionId(), companion);
        }
        Location stand = standBeside(player);
        if (action == CompanionLifecycle.LoginAction.RESPAWN || companion.npc() == null || !companion.npc().isSpawned()) {
            if (!worldGuard.allowed(stand)) {
                return;
            }
            NPC npc = companion.npc();
            if (npc == null) {
                npc = recreate(companion);
            }
            spawnNpc(npc, stand);
        }
        companion.record = companion.record.withSpawned(true, false);
        NPC npc = companion.npc();
        if (npc != null) {
            companion.follow.start(npc);
            companion.follow.tick(npc, player);
        }
        persist(companion);
    }

    private String respawnExisting(Player owner, CompanionRecord savedRecord) {
        LiveCompanion companion = live.get(savedRecord.companionId());
        if (companion == null) {
            companion = createLive(savedRecord);
            live.put(savedRecord.companionId(), companion);
        }
        NPC npc = companion.npc();
        if (npc == null) {
            npc = recreate(companion);
        }
        Location stand = standBeside(owner);
        if (!worldGuard.allowed(stand)) {
            return "WorldGuard blocked the companion from entering that location.";
        }
        spawnNpc(npc, stand);
        companion.record = companion.record.withSpawned(true, false);
        companion.follow.start(npc);
        persist(companion);
        return companion.record.name() + " is ready to travel with you.";
    }

    private void converse(Player player, LiveCompanion companion, String text) {
        if (text == null || text.isBlank()) {
            player.sendMessage(companion.record.name() + " is listening.");
            return;
        }
        if (companion.generating) {
            player.sendMessage("Wait a moment before speaking again.");
            return;
        }
        companion.generating = true;
        UUID npcId = companion.record.npcId() == null ? companion.record.companionId() : companion.record.npcId();
        UUID companionId = companion.record.companionId();
        UUID playerId = player.getUniqueId();
        String personality = personalityText();
        String personalityRaw = personalityRaw();
        String personalityName = settings.personality();
        String companionName = companion.record.name();
        String ownerName = playerName(companion.record.ownerId());
        String speakerName = player.getName();
        PluginSettings chatSettings = plugin.settings().withOllama(settings.ollamaBaseUrl(), settings.chatModel());
        OllamaClient client = overrideClient == null ? plugin.brain().client() : overrideClient;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<OllamaClient.ChatMessage> messages;
            long generation = 0L;
            try {
                if (mind != null) {
                    CompanionMindService.ReplyContext context = mind.prepare(
                            companionId, playerId, text, personalityName, personalityRaw
                    );
                    generation = context.generation();
                    mind.recordTurn(companionId, playerId, npcId, "user", text, generation);
                    messages = CompanionPrompt.build(
                            companionName,
                            ownerName,
                            speakerName,
                            personality,
                            context.history(),
                            text,
                            chatSettings,
                            plugin.promptGuard(),
                            context.layer()
                    );
                } else {
                    messages = CompanionPrompt.build(
                            companionName,
                            ownerName,
                            speakerName,
                            personality,
                            companion.memory.recent(),
                            text,
                            chatSettings,
                            plugin.promptGuard()
                    );
                    companion.memory.append(npcId, playerId, "user", text);
                }
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Unable to prepare companion reply: " + ex.getMessage());
                Bukkit.getScheduler().runTask(plugin, () -> companion.generating = false);
                return;
            }
            long turnGeneration = generation;
            plugin.brain().queue().submit(() -> client.chatPlain(messages)).whenComplete((raw, error) ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (live.get(companion.record.companionId()) != companion) {
                            companion.generating = false;
                            return;
                        }
                        Player online = Bukkit.getPlayer(playerId);
                        if (online == null) {
                            companion.generating = false;
                            return;
                        }
                        String reply;
                        if (error != null || raw == null || raw.isBlank()) {
                            reply = settings.fallbackLine();
                        } else {
                            reply = plugin.promptGuard() == null ? raw.trim() : plugin.promptGuard().filterOutput(raw.trim());
                        }
                        if (reply.isBlank()) {
                            reply = settings.fallbackLine();
                        }
                        if (mind != null) {
                            String spoken = reply;
                            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                                mind.recordTurn(companionId, playerId, npcId, "assistant", spoken, turnGeneration);
                                mind.afterExchange(companionId, playerId, text, spoken, turnGeneration);
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    companion.generating = false;
                                    if (live.get(companion.record.companionId()) != companion) {
                                        return;
                                    }
                                    Player speaker = Bukkit.getPlayer(playerId);
                                    if (speaker != null) {
                                        speak(companion, speaker, spoken);
                                    }
                                });
                            });
                            return;
                        }
                        companion.memory.append(npcId, playerId, "assistant", reply);
                        companion.generating = false;
                        speak(companion, online, reply);
                    }));
        });
    }

    private void speak(LiveCompanion companion, Player player, String message) {
        String line = companion.record.name() + ": " + message;
        player.sendMessage(line);
        NPC npc = companion.npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return;
        }
        Location origin = npc.getEntity().getLocation();
        for (Player nearby : origin.getWorld().getPlayers()) {
            if (!nearby.getUniqueId().equals(player.getUniqueId())
                    && nearby.getLocation().distance(origin) <= settings.chatRadius()) {
                nearby.sendMessage(line);
            }
        }
    }

    private LiveCompanion findAddressed(Player player, String rawMessage) {
        LiveCompanion ownedMatch = null;
        for (LiveCompanion companion : ownedLive(player.getUniqueId())) {
            if (CompanionChat.addressed(rawMessage, companion.record.name())) {
                ownedMatch = companion;
                break;
            }
        }
        if (ownedMatch != null) {
            return ownedMatch;
        }
        LiveCompanion closest = null;
        double best = Double.MAX_VALUE;
        for (LiveCompanion companion : live.values()) {
            if (!CompanionChat.addressed(rawMessage, companion.record.name())) {
                continue;
            }
            NPC npc = companion.npc();
            if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
                continue;
            }
            if (npc.getEntity().getWorld() != player.getWorld()) {
                continue;
            }
            double distance = player.getLocation().distance(npc.getEntity().getLocation());
            if (distance < best) {
                best = distance;
                closest = companion;
            }
        }
        return closest;
    }

    private boolean canAddress(Player player, LiveCompanion companion) {
        NPC npc = companion.npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return false;
        }
        boolean owner = companion.record.ownerId().equals(player.getUniqueId());
        boolean sameWorld = player.getWorld() == npc.getEntity().getWorld();
        double distance = sameWorld ? player.getLocation().distance(npc.getEntity().getLocation()) : Double.MAX_VALUE;
        return CompanionChat.canHear(owner, settings.nearbyPlayersCanTalk(), sameWorld, distance, settings.chatRadius());
    }

    private LiveCompanion nearestAny(Player player) {
        if (player == null) {
            return null;
        }
        return nearest(player, live.values());
    }

    private LiveCompanion nearestOwned(Player player) {
        if (player == null) {
            return null;
        }
        return nearest(player, ownedLive(player.getUniqueId()));
    }

    private LiveCompanion nearest(Player player, Iterable<LiveCompanion> companions) {
        LiveCompanion closest = null;
        double best = Double.MAX_VALUE;
        for (LiveCompanion companion : companions) {
            NPC npc = companion.npc();
            if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
                if (closest == null) {
                    closest = companion;
                }
                continue;
            }
            if (npc.getEntity().getWorld() != player.getWorld()) {
                continue;
            }
            double distance = player.getLocation().distance(npc.getEntity().getLocation());
            if (distance < best) {
                best = distance;
                closest = companion;
            }
        }
        return closest;
    }

    private List<LiveCompanion> ownedLive(UUID ownerId) {
        List<LiveCompanion> owned = new ArrayList<>();
        for (LiveCompanion companion : live.values()) {
            if (companion.record.ownerId().equals(ownerId)) {
                owned.add(companion);
            }
        }
        return owned;
    }

    private List<CompanionRecord> ownedRecords(UUID ownerId) {
        List<CompanionRecord> owned = new ArrayList<>();
        for (CompanionRecord record : saved.values()) {
            if (record.ownerId().equals(ownerId)) {
                owned.add(record);
            }
        }
        for (LiveCompanion companion : live.values()) {
            if (companion.record.ownerId().equals(ownerId) && owned.stream().noneMatch(record -> record.companionId().equals(companion.record.companionId()))) {
                owned.add(companion.record);
            }
        }
        return owned;
    }

    private CompanionRecord firstDespawned(List<CompanionRecord> owned) {
        for (CompanionRecord record : owned) {
            LiveCompanion liveCompanion = live.get(record.companionId());
            if (liveCompanion == null || !liveCompanion.spawned()) {
                return record;
            }
        }
        return null;
    }

    private LiveCompanion createLive(CompanionRecord record) {
        CompanionInventoryStore inventoryStore = poolHolder == null
                ? null
                : new CompanionInventoryStore(poolHolder.pool, record.companionId());
        LiveCompanion companion = new LiveCompanion(record);
        companion.inventory = new AvatarInventoryService(
                plugin,
                AvatarInventorySettings.from(plugin.getConfig()),
                new CompanionInventoryHost(companion)
        );
        if (inventoryStore != null) {
            companion.inventory.attachStore(inventoryStore);
            companion.inventory.loadAsync();
        }
        companion.follow = new NpcFollowRuntime(new FollowHost(companion), followTuning());
        companion.memory = new CompanionMemory(settings.maxHistoryTurns());
        companion.tickets = new CompanionTickets(plugin);
        if (mind != null) {
            UUID companionId = record.companionId();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                    mind.ensurePersonality(companionId, settings.personality(), personalityRaw()));
        }
        return companion;
    }

    private NPC recreate(LiveCompanion companion) {
        NPC existing = companion.npc();
        if (existing != null) {
            return existing;
        }
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, companion.record.name());
        npc.getOrAddTrait(CompanionTrait.class);
        applySafety(npc);
        companion.record = companion.record.withNpc(npc.getUniqueId(), npc.getId());
        return npc;
    }

    private void spawnParked(CompanionRecord record) {
        Location location = parkedLocation(record);
        if (location == null || !worldGuard.allowed(location)) {
            return;
        }
        LiveCompanion companion = live.get(record.companionId());
        if (companion == null) {
            companion = createLive(record);
            live.put(record.companionId(), companion);
        }
        NPC npc = companion.npc();
        if (npc == null) {
            npc = recreate(companion);
        }
        spawnNpc(npc, location);
        companion.record = companion.record.withSpawned(true, true);
        companion.follow.pauseWaiting(npc);
    }

    private void retryParked() {
        for (CompanionRecord record : saved.values()) {
            if (record.parked() && record.spawned()) {
                Player owner = Bukkit.getPlayer(record.ownerId());
                if (owner != null && owner.isOnline()) {
                    continue;
                }
                LiveCompanion companion = live.get(record.companionId());
                if (companion == null || !companion.spawned()) {
                    spawnParked(record);
                }
            }
        }
    }

    private void spawnNpc(NPC npc, Location location) {
        if (npc == null || location == null || location.getWorld() == null) {
            return;
        }
        applySafety(npc);
        if (npc.isSpawned()) {
            npc.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } else {
            npc.spawn(location);
        }
        applySafety(npc);
    }

    private void despawnNpc(NPC npc) {
        if (npc != null && npc.isSpawned()) {
            npc.despawn(DespawnReason.PLUGIN);
        }
    }

    private void removeNpc(NPC npc) {
        despawnNpc(npc);
        if (npc != null) {
            CitizensAPI.getNPCRegistry().deregister(npc);
        }
    }

    private void applySafety(NPC npc) {
        if (npc == null) {
            return;
        }
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.PICKUP_ITEMS, false);
        npc.data().setPersistent(NPC.Metadata.DROPS_ITEMS, false);
        npc.data().setPersistent(NPC.Metadata.DAMAGE_OTHERS, false);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        npc.data().setPersistent(NPC.Metadata.KEEP_CHUNK_LOADED, true);
        npc.data().setPersistent(NPC.Metadata.REMOVE_FROM_TABLIST, true);
        if (npc.getEntity() instanceof Player player) {
            player.setOp(false);
            player.setInvulnerable(true);
            player.setCanPickupItems(false);
        }
        if (npc.getEntity() instanceof LivingEntity living) {
            living.setInvulnerable(true);
            living.setCollidable(false);
            living.setRemoveWhenFarAway(false);
        }
    }

    private Location standBeside(Player owner) {
        NpcFollowRuntime runtime = new NpcFollowRuntime(new FollowHost(null), followTuning());
        return runtime.standLocation(owner);
    }

    private Location parkedLocation(CompanionRecord record) {
        World world = Bukkit.getWorld(record.world());
        if (world == null) {
            return null;
        }
        return new Location(world, record.x(), record.y(), record.z(), record.yaw(), record.pitch());
    }

    private NpcFollowRuntime.Tuning followTuning() {
        return new NpcFollowRuntime.Tuning(
                settings.followDistance(),
                settings.catchUpDistance(),
                plugin.getConfig().getInt("avatar.follow.stall-seconds", 4) * 1000L,
                plugin.avatarSettings().walkSpeed(),
                plugin.avatarSettings().flySpeed(),
                plugin.avatarSettings().arriveDistance(),
                plugin.avatarSettings().followRefreshTicks(),
                false
        );
    }

    private String personalityText() {
        Personality personality = plugin.personalities().find(settings.personality()).orElse(null);
        if (personality != null && !personality.text().isBlank()) {
            return personality.text();
        }
        return "You are a helpful, friendly adventuring companion. Stay in character and speak briefly.";
    }

    public String personalityRaw() {
        if (plugin.personalities() != null && plugin.personalities().isBlocked(settings.personality())) {
            return personalityText();
        }
        Path folder = plugin.personalities() == null ? null : plugin.personalities().folder();
        if (folder != null) {
            for (String extension : List.of(".md", ".txt")) {
                Path file = folder.resolve(settings.personality() + extension);
                if (Files.isRegularFile(file)) {
                    try {
                        return Files.readString(file);
                    } catch (IOException ignored) {
                        break;
                    }
                }
            }
        }
        return personalityText();
    }

    public CompanionMindService mind() {
        return mind;
    }

    public LiveCompanion ownedCompanion(Player player) {
        return nearestOwned(player);
    }

    public LiveCompanion inspectableCompanion(Player player) {
        LiveCompanion owned = nearestOwned(player);
        if (owned != null) {
            return owned;
        }
        if (player != null && (player.hasPermission("cit2ai.companion.admin") || player.hasPermission("cit2ai.admin"))) {
            return nearestAny(player);
        }
        return null;
    }

    public UUID resolvePlayer(String nameOrUuid) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(nameOrUuid);
        } catch (IllegalArgumentException ignored) {
            Player online = Bukkit.getPlayerExact(nameOrUuid);
            if (online != null) {
                return online.getUniqueId();
            }
            return Bukkit.getOfflinePlayer(nameOrUuid).getUniqueId();
        }
    }

    public String confirmKey(UUID actor, String action) {
        return actor + ":" + action;
    }

    public boolean takeConfirm(UUID actor, String action) {
        PendingConfirm pending = pendingConfirm.get(actor);
        if (pending == null || !pending.action.equals(action) || pending.expiresAt < System.currentTimeMillis()) {
            pendingConfirm.put(actor, new PendingConfirm(action, System.currentTimeMillis() + 20_000L));
            return false;
        }
        pendingConfirm.remove(actor);
        return true;
    }

    private OllamaClient mindChatClient() {
        PluginSettings chat = plugin.settings().withOllama(
                mindSettings == null ? settings.ollamaBaseUrl() : mindSettings.chatUrl(),
                mindSettings == null ? settings.chatModel() : mindSettings.chatModel()
        );
        return new OllamaClient(chat);
    }

    private OllamaClient mindEmbedClient() {
        PluginSettings embed = plugin.settings().withOllama(
                mindSettings == null ? settings.ollamaBaseUrl() : mindSettings.embedUrl(),
                mindSettings == null ? settings.chatModel() : mindSettings.chatModel(),
                mindSettings == null ? "nomic-embed-text" : mindSettings.embedModel()
        );
        return new OllamaClient(embed);
    }

    private record PendingConfirm(String action, long expiresAt) {
    }

    private String playerName(UUID ownerId) {
        Player online = Bukkit.getPlayer(ownerId);
        if (online != null) {
            return online.getName();
        }
        String name = Bukkit.getOfflinePlayer(ownerId).getName();
        return name == null ? "your companion" : name;
    }

    private String avatarName() {
        return plugin.avatar() == null ? "" : plugin.avatar().spokenName();
    }

    private void persist(LiveCompanion companion) {
        if (store == null || companion == null) {
            return;
        }
        CompanionRecord snapshot = snapshot(companion);
        companion.record = snapshot;
        saved.put(snapshot.companionId(), snapshot);
        plugin.storageRunLogged("save companion", () -> store.save(snapshot));
    }

    private void persistNow(LiveCompanion companion) {
        if (store == null || companion == null) {
            return;
        }
        CompanionRecord snapshot = snapshot(companion);
        companion.record = snapshot;
        saved.put(snapshot.companionId(), snapshot);
        store.save(snapshot);
    }

    private CompanionRecord snapshot(LiveCompanion companion) {
        NPC npc = companion.npc();
        CompanionRecord record = companion.record;
        if (npc != null && npc.isSpawned() && npc.getEntity() != null) {
            Location loc = npc.getEntity().getLocation();
            record = record.withPose(
                    loc.getWorld().getName(),
                    loc.getX(),
                    loc.getY(),
                    loc.getZ(),
                    loc.getYaw(),
                    loc.getPitch()
            );
        }
        return record;
    }

    private void refreshClient() {
        if (settings.overridesOllama(plugin.settings())) {
            PluginSettings overridden = plugin.settings().withOllama(settings.ollamaBaseUrl(), settings.chatModel());
            this.overrideClient = new OllamaClient(overridden);
        } else {
            this.overrideClient = null;
        }
    }

    private long epochOf(UUID ownerId) {
        return ownerEpoch.computeIfAbsent(ownerId, ignored -> new AtomicLong()).get();
    }

    private void bumpEpoch(UUID ownerId) {
        ownerEpoch.computeIfAbsent(ownerId, ignored -> new AtomicLong()).incrementAndGet();
    }

    public static final class LiveCompanion {
        private CompanionRecord record;
        private AvatarInventoryService inventory;
        private NpcFollowRuntime follow;
        private CompanionMemory memory;
        private CompanionTickets tickets;
        private boolean generating;

        private LiveCompanion(CompanionRecord record) {
            this.record = record;
        }

        public NPC npc() {
            if (record.npcId() == null) {
                return null;
            }
            return CitizensAPI.getNPCRegistry().getByUniqueId(record.npcId());
        }

        public boolean spawned() {
            NPC npc = npc();
            return npc != null && npc.isSpawned();
        }

        public AvatarInventoryService inventory() {
            return inventory;
        }

        public UUID companionId() {
            return record.companionId();
        }

        public UUID ownerId() {
            return record.ownerId();
        }
    }

    private final class CompanionInventoryHost implements InventoryHost {
        private final LiveCompanion companion;

        private CompanionInventoryHost(LiveCompanion companion) {
            this.companion = companion;
        }

        @Override
        public NPC npc() {
            return companion.npc();
        }

        @Override
        public String displayName() {
            return companion.record.name();
        }

        @Override
        public String noun() {
            return "companion";
        }

        @Override
        public boolean privilegedHolder(Player player) {
            return player != null && companion.record.ownerId().equals(player.getUniqueId());
        }

        @Override
        public void speak(Player player, String message) {
            CompanionService.this.speak(companion, player, message);
        }

        @Override
        public void publish(String type, Map<String, String> data) {
        }

        @Override
        public void onUnhandledChat(Player player, String text, String rawMessage) {
            converse(player, companion, text);
        }
    }

    private final class FollowHost implements NpcFollowRuntime.Host {
        private final LiveCompanion companion;

        private FollowHost(LiveCompanion companion) {
            this.companion = companion;
        }

        @Override
        public org.bukkit.plugin.Plugin plugin() {
            return plugin;
        }

        @Override
        public NPC npc() {
            return companion == null ? null : companion.npc();
        }

        @Override
        public WorldGuardGuard worldGuard() {
            return worldGuard;
        }

        @Override
        public void holdTickets(Location location) {
            if (companion != null && location != null) {
                companion.tickets.update(location);
            }
        }

        @Override
        public void pinChunk(World world, int chunkX, int chunkZ) {
            if (companion != null) {
                companion.tickets.pin(world, chunkX, chunkZ);
            }
        }

        @Override
        public void unpinChunk(World world, int chunkX, int chunkZ) {
            if (companion != null) {
                companion.tickets.unpin(world, chunkX, chunkZ);
            }
        }

        @Override
        public void onCatchUp(Player player, Location dest) {
        }

        @Override
        public void onStuck(Player player, double distance) {
            plugin.getLogger().info("[companion] follow stuck player=" + player.getName()
                    + " distance=" + String.format(java.util.Locale.ROOT, "%.2f", distance) + "; catching up");
        }
    }

    private record DatabasePoolHolder(net.cit2ai.storage.DatabasePool pool) {
    }

    private static final class CompanionTickets {
        private final AvatarChunkTickets tickets;

        private CompanionTickets(Cit2AiPlugin plugin) {
            this.tickets = new AvatarChunkTickets(plugin.chunkTickets());
        }

        private void update(Location location) {
            if (location == null || location.getWorld() == null) {
                return;
            }
            tickets.update(location.getWorld(), location.getBlockX(), location.getBlockZ(), 2);
        }

        private void pin(World world, int chunkX, int chunkZ) {
            tickets.pinChunk(world, chunkX, chunkZ);
        }

        private void unpin(World world, int chunkX, int chunkZ) {
            tickets.unpinChunk(world, chunkX, chunkZ);
        }

        private void releaseOwned() {
            tickets.releaseOwned();
        }
    }
}
