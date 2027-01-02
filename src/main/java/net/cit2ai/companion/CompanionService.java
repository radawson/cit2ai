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
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CompanionService {
    private final Cit2AiPlugin plugin;
    private final WorldGuardGuard worldGuard;
    private CompanionSettings settings;
    private CompanionStore store;
    private DatabasePoolHolder poolHolder;
    private final Map<UUID, LiveCompanion> live = new ConcurrentHashMap<>();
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
    }

    public void reload(CompanionSettings settings) {
        this.settings = settings;
        refreshClient();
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
            return;
        }
        plugin.storageCall(store::loadAll).whenComplete((records, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null || records == null) {
                return;
            }
            for (CompanionRecord record : records) {
                Player owner = Bukkit.getPlayer(record.ownerId());
                if (owner != null && owner.isOnline()) {
                    onOwnerJoin(owner, record);
                } else if (record.parked() && record.spawned()) {
                    spawnFromRecord(record, parkedLocation(record), true);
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
        if (!plugin.storageReady() || store == null) {
            return "cit2ai storage is still starting. Try again in a moment.";
        }
        LiveCompanion existing = live.get(owner.getUniqueId());
        CompanionRecord saved = existing == null ? loadNow(owner.getUniqueId()) : existing.record;
        int count = saved == null && existing == null ? 0 : 1;
        if (!CompanionLifecycle.canSummon(count, settings.maxPerPlayer()) && (existing == null || !existing.spawned())) {
            if (saved != null && !saved.spawned()) {
                return respawnExisting(owner, saved);
            }
        }
        if (existing != null && existing.spawned()) {
            return existing.record.name() + " is already with you.";
        }
        if (saved != null) {
            return respawnExisting(owner, saved);
        }
        if (!CompanionLifecycle.canSummon(0, settings.maxPerPlayer())) {
            return "You already have the maximum number of companions.";
        }
        String name = requestedName == null || requestedName.isBlank() ? settings.defaultName() : requestedName.trim();
        Location stand = standBeside(owner);
        if (!worldGuard.allowed(stand)) {
            return "WorldGuard blocked the companion from entering that location.";
        }
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, name);
        npc.getOrAddTrait(CompanionTrait.class);
        applySafety(npc);
        CompanionRecord record = new CompanionRecord(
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
        live.put(owner.getUniqueId(), companion);
        spawnNpc(npc, stand);
        companion.follow.start(npc);
        persist(companion);
        return name + " is ready to travel with you.";
    }

    public String dismiss(Player owner) {
        if (owner == null) {
            return "Only players can dismiss a companion.";
        }
        LiveCompanion companion = live.remove(owner.getUniqueId());
        CompanionRecord record = companion == null ? loadNow(owner.getUniqueId()) : companion.record;
        if (record == null) {
            return "You do not have a companion.";
        }
        if (companion != null) {
            companion.inventory.captureFromNpc(companion.npc());
            despawnNpc(companion.npc());
            companion.tickets.releaseOwned();
        } else if (record.npcId() != null) {
            NPC npc = CitizensAPI.getNPCRegistry().getByUniqueId(record.npcId());
            despawnNpc(npc);
            if (npc != null) {
                CitizensAPI.getNPCRegistry().deregister(npc);
            }
        }
        plugin.storageRunLogged("delete companion", () -> {
            store.delete(owner.getUniqueId());
            if (poolHolder != null) {
                new CompanionInventoryStore(poolHolder.pool, owner.getUniqueId()).delete();
            }
        });
        return record.name() + " has been dismissed.";
    }

    public String rename(Player owner, String name) {
        if (owner == null) {
            return "Only players can rename a companion.";
        }
        if (name == null || name.isBlank()) {
            return "Usage: /cit2ai companion rename <name>";
        }
        LiveCompanion companion = live.get(owner.getUniqueId());
        if (companion == null) {
            return "You do not have a companion.";
        }
        String trimmed = name.trim();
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
        LiveCompanion companion = companionFor(player);
        return companion == null ? null : companion.inventory;
    }

    public boolean onAddressedChat(Player player, String rawMessage) {
        if (!settings.enabled() || player == null) {
            return false;
        }
        if (AvatarChatAddressing.isServerBroadcastCommand(rawMessage)) {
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
        NPC npc = CitizensAPI.getNPCRegistry().getNPC(clicked);
        LiveCompanion companion = liveForNpc(npc);
        if (companion == null) {
            return;
        }
        onAddressedChat(player, companion.record.name() + ", hello");
    }

    public boolean giveHeld(Player player, boolean sneaking) {
        LiveCompanion companion = nearestOwnedOrNearby(player);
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
        LiveCompanion companion = live.get(player.getUniqueId());
        if (companion == null) {
            return;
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
            live.remove(player.getUniqueId());
            return;
        }
        if (action == CompanionLifecycle.LogoutAction.PARK) {
            companion.follow.pauseWaiting(companion.npc());
            companion.record = companion.record.withSpawned(true, true);
            persist(companion);
        }
    }

    public void onOwnerJoin(Player player) {
        if (player == null || store == null) {
            return;
        }
        plugin.storageCall(() -> store.load(player.getUniqueId())).whenComplete((record, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (error != null || record == null || record.isEmpty()) {
                        return;
                    }
                    onOwnerJoin(player, record.get());
                }));
    }

    public void onOwnerWorldChange(Player player) {
        LiveCompanion companion = live.get(player.getUniqueId());
        if (companion == null || !companion.spawned()) {
            return;
        }
        NPC npc = companion.npc();
        if (npc != null) {
            companion.follow.catchUp(npc, player);
        }
    }

    public void tick() {
        if (!settings.enabled()) {
            return;
        }
        for (LiveCompanion companion : live.values()) {
            NPC npc = companion.npc();
            Player owner = Bukkit.getPlayer(companion.record.ownerId());
            if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
                if (companion.record.spawned() && owner != null && owner.isOnline()) {
                    spawnNpc(npc == null ? recreate(companion) : npc, standBeside(owner));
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

    private void onOwnerJoin(Player player, CompanionRecord record) {
        CompanionLifecycle.LoginAction action = CompanionLifecycle.onLogin(true, record.spawned(), record.parked());
        if (action == CompanionLifecycle.LoginAction.NONE) {
            return;
        }
        LiveCompanion companion = live.get(player.getUniqueId());
        if (companion == null) {
            companion = createLive(record);
            live.put(player.getUniqueId(), companion);
        }
        Location stand = standBeside(player);
        if (action == CompanionLifecycle.LoginAction.RESPAWN || companion.npc() == null || !companion.npc().isSpawned()) {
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

    private String respawnExisting(Player owner, CompanionRecord saved) {
        LiveCompanion companion = live.get(owner.getUniqueId());
        if (companion == null) {
            companion = createLive(saved);
            live.put(owner.getUniqueId(), companion);
        }
        NPC npc = companion.npc();
        if (npc == null) {
            npc = recreate(companion);
        }
        spawnNpc(npc, standBeside(owner));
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
        UUID npcId = companion.record.npcId() == null ? companion.record.ownerId() : companion.record.npcId();
        companion.memory.append(npcId, player.getUniqueId(), "user", text);
        String personality = personalityText();
        PluginSettings chatSettings = plugin.settings().withOllama(settings.ollamaBaseUrl(), settings.chatModel());
        List<OllamaClient.ChatMessage> messages = CompanionPrompt.build(
                companion.record.name(),
                playerName(companion.record.ownerId()),
                player.getName(),
                personality,
                companion.memory.recent(),
                text,
                chatSettings,
                plugin.promptGuard()
        );
        OllamaClient client = overrideClient == null ? plugin.brain().client() : overrideClient;
        plugin.brain().queue().submit(() -> client.chatPlain(messages)).whenComplete((raw, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    companion.generating = false;
                    Player online = Bukkit.getPlayer(player.getUniqueId());
                    if (online == null) {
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
                    companion.memory.append(npcId, player.getUniqueId(), "assistant", reply);
                    speak(companion, online, reply);
                }));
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
        LiveCompanion owned = live.get(player.getUniqueId());
        if (owned != null && CompanionChat.addressed(rawMessage, owned.record.name())) {
            return owned;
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

    private LiveCompanion companionFor(Player player) {
        if (player == null) {
            return null;
        }
        LiveCompanion owned = live.get(player.getUniqueId());
        if (owned != null) {
            return owned;
        }
        return nearestOwnedOrNearby(player);
    }

    private LiveCompanion nearestOwnedOrNearby(Player player) {
        if (player == null) {
            return null;
        }
        LiveCompanion owned = live.get(player.getUniqueId());
        if (owned != null && owned.spawned()) {
            return owned;
        }
        LiveCompanion closest = null;
        double best = Double.MAX_VALUE;
        for (LiveCompanion companion : live.values()) {
            NPC npc = companion.npc();
            if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
                continue;
            }
            if (npc.getEntity().getWorld() != player.getWorld()) {
                continue;
            }
            double distance = player.getLocation().distance(npc.getEntity().getLocation());
            if (distance <= 8.0 && distance < best) {
                best = distance;
                closest = companion;
            }
        }
        return closest;
    }

    private LiveCompanion createLive(CompanionRecord record) {
        CompanionInventoryStore inventoryStore = poolHolder == null
                ? null
                : new CompanionInventoryStore(poolHolder.pool, record.ownerId());
        LiveCompanion companion = new LiveCompanion(record);
        companion.inventory = new AvatarInventoryService(
                plugin,
                AvatarInventorySettings.from(plugin.getConfig()),
                new CompanionInventoryHost(companion)
        );
        if (inventoryStore != null) {
            companion.inventory.attachStore(inventoryStore);
            companion.inventory.loadNow();
            companion.inventory.applyLoaded();
        }
        companion.follow = new NpcFollowRuntime(new FollowHost(companion), followTuning());
        companion.memory = new CompanionMemory(settings.maxHistoryTurns());
        companion.tickets = new CompanionTickets(plugin);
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
        companion.record = new CompanionRecord(
                companion.record.ownerId(),
                npc.getUniqueId(),
                npc.getId(),
                companion.record.name(),
                companion.record.world(),
                companion.record.x(),
                companion.record.y(),
                companion.record.z(),
                companion.record.yaw(),
                companion.record.pitch(),
                companion.record.spawned(),
                companion.record.parked(),
                System.currentTimeMillis()
        );
        return npc;
    }

    private void spawnFromRecord(CompanionRecord record, Location location, boolean parked) {
        LiveCompanion companion = createLive(record);
        live.put(record.ownerId(), companion);
        NPC npc = companion.npc();
        if (npc == null) {
            npc = recreate(companion);
        }
        if (location != null) {
            spawnNpc(npc, location);
        }
        companion.record = companion.record.withSpawned(true, parked);
        if (parked) {
            companion.follow.pauseWaiting(npc);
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
        Location loc = owner.getLocation();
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

    private String playerName(UUID ownerId) {
        Player online = Bukkit.getPlayer(ownerId);
        if (online != null) {
            return online.getName();
        }
        String name = Bukkit.getOfflinePlayer(ownerId).getName();
        return name == null ? "your companion" : name;
    }

    private CompanionRecord loadNow(UUID ownerId) {
        if (store == null) {
            return null;
        }
        try {
            return store.load(ownerId).orElse(null);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Unable to load companion: " + ex.getMessage());
            return null;
        }
    }

    private void persist(LiveCompanion companion) {
        if (store == null || companion == null) {
            return;
        }
        CompanionRecord snapshot = snapshot(companion);
        companion.record = snapshot;
        plugin.storageRunLogged("save companion", () -> store.save(snapshot));
    }

    private void persistNow(LiveCompanion companion) {
        if (store == null || companion == null) {
            return;
        }
        store.save(snapshot(companion));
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
            this.tickets = new AvatarChunkTickets(plugin);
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
            tickets.releaseAll();
        }
    }
}
