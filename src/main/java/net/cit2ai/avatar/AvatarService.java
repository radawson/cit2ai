package net.cit2ai.avatar;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.camera.CameraMath;
import net.cit2ai.safety.ScanMode;
import net.cit2ai.camera.SnapshotService;
import net.cit2ai.citizens.AvatarTrait;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.ai.Navigator;
import net.citizensnpcs.api.ai.NavigatorParameters;
import net.citizensnpcs.api.event.DespawnReason;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class AvatarService {
    private final Cit2AiPlugin plugin;
    private final AvatarJobRegistry jobs = new AvatarJobRegistry();
    private final AvatarChunkTickets tickets;
    private final WorldGuardGuard worldGuard;
    private final SnapshotService snapshots;
    private AvatarSettings settings;
    private AvatarCompanionSettings companionSettings;
    private AvatarAbilities abilities;
    private final AvatarEventBus events;
    private AvatarStateStore store;
    private UUID npcId;
    private boolean flying;
    private boolean following;
    private boolean companion;
    private UUID followTarget;
    private long lastActiveMs;
    private long lastPersistMs;
    private long lastHostileScanMs;
    private long lastLocationEventMs;
    private String lastCompanionWorld;
    private Location lastCompanionLocation;
    private Location moveTarget;
    private boolean ticketsHeld;
    private long motionEpoch;
    private boolean moveChunkReady;
    private boolean catchUpPending;
    private long catchUpRetryAfterMs;
    private String spawnedName;
    private String persistedName;
    private CompanionMath.FollowStance followStance;
    private Location lastFollowStand;
    private int followRefreshCounter;
    private final FollowStallWatch stallWatch = new FollowStallWatch();
    private long lastFollowPathMs;
    private long followPathIdleSinceMs;
    private AvatarSkin currentSkin = AvatarSkin.defaults();
    private String companionName = "";
    private boolean lastSpawned;
    private boolean companionWaiting;
    private final AvatarMojangSkin mojangSkins = new AvatarMojangSkin();
    private boolean applyingPlan;
    private boolean spawnPending;
    private boolean unexpectedDespawnLogged;
    private long respawnRetryAfterMs;

    public AvatarService(Cit2AiPlugin plugin, AvatarSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.companionSettings = AvatarCompanionSettings.from(plugin.getConfig());
        this.abilities = new AvatarAbilities(companionSettings);
        this.events = new AvatarEventBus(companionSettings.eventBuffer());
        this.tickets = new AvatarChunkTickets(plugin);
        this.worldGuard = new WorldGuardGuard(plugin.getLogger());
        this.snapshots = new SnapshotService(plugin, settings);
        this.currentSkin = settings.skin();
    }

    public void attachStore(AvatarStateStore store) {
        this.store = store;
    }

    public void reload(AvatarSettings settings) {
        this.settings = settings;
        this.companionSettings = AvatarCompanionSettings.from(plugin.getConfig());
        this.abilities = new AvatarAbilities(companionSettings);
        snapshots.reload(settings);
    }

    public AvatarEventBus events() {
        return events;
    }

    public AvatarAbilities abilities() {
        return abilities;
    }

    public boolean companionActive() {
        return companion && following && !companionWaiting;
    }

    public String companionPlayerName() {
        if (!companion) {
            return "";
        }
        return followPlayerName();
    }

    public String followPlayerName() {
        if (!following || followTarget == null) {
            return "";
        }
        Player player = Bukkit.getPlayer(followTarget);
        if (player != null) {
            return player.getName();
        }
        if (companionName != null && !companionName.isBlank()) {
            return companionName;
        }
        AvatarJob job = jobs.active();
        if (job != null && job.followPlayer() != null) {
            return job.followPlayer();
        }
        return "";
    }

    public AvatarSettings settings() {
        return settings;
    }

    public AvatarJobRegistry jobs() {
        return jobs;
    }

    public SnapshotService snapshots() {
        return snapshots;
    }

    public WorldGuardGuard worldGuard() {
        return worldGuard;
    }

    public void restoreIfNeeded() {
        if (!settings.persist() || !settings.restoreOnEnable() || store == null) {
            return;
        }
        plugin.storageCall(store::load).whenComplete((state, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (error != null || state == null || state.isEmpty()) {
                return;
            }
            AvatarPresence.Plan plan = AvatarPresence.restore(
                    state.get(),
                    settings.persist(),
                    settings.restoreOnEnable(),
                    settings.defaultName()
            );
            applyPlan(plan, false);
        }));
    }

    public String reloadAvatar() {
        plugin.reloadPlugin();
        AvatarSettings fresh = plugin.avatarSettings();
        reload(fresh);
        AvatarState saved = loadStateNow();
        NPC npc = npc();
        boolean liveSpawned = npc != null && npc.isSpawned() && npc.getEntity() != null;
        if (!liveSpawned && (saved == null || !saved.spawned())) {
            return "Avatar is not spawned.";
        }
        Location live = liveSpawned ? npc.getEntity().getLocation() : null;
        AvatarPresence.Plan plan = AvatarPresence.reload(
                saved,
                live == null || live.getWorld() == null ? null : live.getWorld().getName(),
                live == null ? null : live.getX(),
                live == null ? null : live.getY(),
                live == null ? null : live.getZ(),
                live == null ? null : live.getYaw(),
                live == null ? null : live.getPitch(),
                flying,
                companion,
                followTarget,
                companionName,
                fresh.defaultName(),
                skinForReload(fresh.skin(), saved)
        );
        if (!plan.restore()) {
            return "No saved avatar state to reload.";
        }
        String applied = applyPlan(plan, true);
        persistSoon();
        return applied;
    }

    public String rename(String name) {
        if (name == null || name.isBlank()) {
            return "Usage: /cit2ai avatar rename <name>";
        }
        String npcName = name.trim();
        spawnedName = npcName;
        persistedName = npcName;
        NPC npc = npc();
        if (npc != null) {
            npc.setName(npcName);
            applySkin(npc);
        }
        persistSoon();
        return "Avatar renamed to " + npcName + ".";
    }

    public String setSkin(String requested) {
        if (requested == null || requested.isBlank()) {
            return "Usage: /cit2ai avatar skin <player|clear>";
        }
        if (requested.equalsIgnoreCase("clear") || requested.equalsIgnoreCase("none")) {
            currentSkin = AvatarSkin.defaults();
            NPC npc = npc();
            if (npc != null) {
                applySkin(npc);
            }
            persistSoon();
            return "Avatar skin cleared. The default skin stays independent of the name.";
        }
        AvatarSkin requestedSkin = AvatarSkin.player(requested);
        AvatarSkin cached = currentSkin.samePlayer(requestedSkin.playerName()) ? currentSkin : requestedSkin;
        currentSkin = cached;
        NPC npc = npc();
        if (npc != null) {
            applySkin(npc);
        }
        refreshPlayerSkin(requestedSkin, cached);
        persistSoon();
        return "Avatar skin set to Mojang profile " + requestedSkin.playerName() + ".";
    }

    public boolean canAddress(Player player) {
        if (player == null) {
            return false;
        }
        NPC npc = npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return false;
        }
        boolean companionSpeaker = companion && followTarget != null && followTarget.equals(player.getUniqueId());
        boolean sameWorld = player.getWorld() == npc.getEntity().getWorld();
        double distance = sameWorld ? player.getLocation().distance(npc.getEntity().getLocation()) : Double.MAX_VALUE;
        return AvatarChatAddressing.inHearingRange(companionSpeaker, sameWorld, distance, settings.askRadius());
    }

    public String spawn(Location location, String name) {
        if (location == null || location.getWorld() == null) {
            return "Unknown spawn location.";
        }
        if (!worldGuard.allowed(location)) {
            return "WorldGuard blocked the avatar from entering that location.";
        }
        NPC existing = npc();
        String npcName = AvatarNames.resolveSpawnName(
                name,
                existing == null ? spawnedName : existing.getName(),
                settings.defaultName()
        );
        spawnedName = npcName;
        persistedName = npcName;
        if (currentSkin == null || currentSkin.isDefault()) {
            currentSkin = settings.skin();
        }
        refreshConfiguredSkin();
        stop("spawn");
        existing = npc();
        if (existing != null) {
            if (!npcName.equals(existing.getName())) {
                existing.setName(npcName);
            }
            lastSpawned = true;
            applySafety(existing);
            markActive();
            ChunkLoad ready = relocate(location);
            persistSoon();
            if (ready == ChunkLoad.READY && existing.isSpawned()) {
                return where();
            }
            if (ready == ChunkLoad.MISSING) {
                return "Avatar spawn chunk is not generated at that location.";
            }
            return pendingAt("Avatar relocation pending", location);
        }
        ChunkLoad ready = spawnAt(location, npcName, null, false);
        persistSoon();
        NPC spawned = npc();
        if (ready == ChunkLoad.READY && spawned != null && spawned.isSpawned()) {
            return where();
        }
        if (ready == ChunkLoad.MISSING) {
            return "Avatar spawn chunk is not generated at that location.";
        }
        return pendingAt("Avatar spawn pending", location);
    }

    public String despawn() {
        stop("despawned");
        NPC npc = npc();
        if (npc != null) {
            npc.despawn(DespawnReason.PLUGIN);
        }
        tickets.releaseAll();
        ticketsHeld = false;
        lastSpawned = false;
        spawnPending = false;
        unexpectedDespawnLogged = false;
        respawnRetryAfterMs = 0L;
        companion = false;
        following = false;
        followTarget = null;
        companionName = "";
        companionWaiting = false;
        stallWatch.reset();
        persist(false, false);
        return "Avatar despawned.";
    }

    public String where() {
        NPC npc = npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return "Avatar is not spawned.";
        }
        Location eye = eyeLocation(npc);
        String pose = String.format(Locale.ROOT,
                "world=%s x=%.3f y=%.3f z=%.3f yaw=%.2f pitch=%.2f flying=%s tickets=%d",
                eye.getWorld().getName(),
                eye.getX(),
                eye.getY(),
                eye.getZ(),
                eye.getYaw(),
                eye.getPitch(),
                flying,
                tickets.heldCount());
        String target = followPlayerName();
        if (target.isBlank()) {
            return pose;
        }
        return pose + (companion ? " companion=" : " follow=") + target;
    }

    public String walk(Location target) {
        return startMove(target, false);
    }

    public String fly(Location target) {
        return startMove(target, true);
    }

    public String teleport(Location target) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        if (target == null || target.getWorld() == null) {
            return "Unknown teleport destination.";
        }
        if (!worldGuard.allowed(target)) {
            return "WorldGuard blocked the avatar from entering that location.";
        }
        stop("teleport");
        markActive();
        holdTickets(target);
        AvatarJob job = jobs.start(new AvatarJob(
                AvatarJob.Kind.TELEPORT,
                target.getWorld().getName(),
                target.getX(),
                target.getY(),
                target.getZ(),
                null
        ));
        loadChunkThen(target, () -> {
            NPC current = npc();
            if (current == null) {
                job.transition(AvatarJob.Status.FAILED, "avatar missing");
                return;
            }
            teleportLoaded(current, target);
            applyLook(current, target.getYaw(), target.getPitch());
            job.transition(AvatarJob.Status.ARRIVED, "teleported");
            persistSoon();
        }, () -> job.transition(AvatarJob.Status.BLOCKED, "destination chunk is not generated"), job);
        return job.summary();
    }

    public String look(LocationParser.Target target) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        markActive();
        Location eye = eyeLocation(npc);
        if (target.hasLook() && !target.hasPosition()) {
            applyLook(npc, target.yaw(), target.pitch());
            persistSoon();
            return where();
        }
        if (!target.hasPosition()) {
            return "Usage: look <x> <y> <z> or look <yaw> <pitch>";
        }
        CameraMath.LookAngles angles = CameraMath.lookAt(
                eye.getX(), eye.getY(), eye.getZ(),
                target.x(), target.y(), target.z()
        );
        applyLook(npc, angles.yaw(), angles.pitch());
        persistSoon();
        return where();
    }

    public String follow(String playerName) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        Player player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) {
            return "Player '" + playerName + "' is not online.";
        }
        if (!worldGuard.allowed(player.getLocation())) {
            return "WorldGuard blocked the avatar from following into that location.";
        }
        return startFollow(player, false);
    }

    public String companion(String playerName) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        Player player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) {
            return "Player '" + playerName + "' is not online.";
        }
        if (!worldGuard.allowed(player.getLocation())) {
            return "WorldGuard blocked the avatar from accompanying that player.";
        }
        String started = startFollow(player, true);
        publish("companion_start", Map.of(
                "player", player.getName(),
                "world", player.getWorld().getName()
        ));
        return started + " companion=" + player.getName();
    }

    public String companionOff() {
        if (!companion && !following) {
            return "Companion mode is already off.";
        }
        String player = followPlayerName();
        stop("companion off");
        companionName = "";
        companionWaiting = false;
        persistSoon();
        publish("companion_stop", Map.of("player", player));
        return "Companion mode off.";
    }

    private String startFollow(Player player, boolean companionMode) {
        NPC npc = requireSpawned();
        stop(companionMode ? "companion" : "follow");
        markActive();
        following = true;
        companion = companionMode;
        followTarget = player.getUniqueId();
        companionName = player.getName();
        companionWaiting = false;
        flying = false;
        npc.setFlyable(false);
        lastCompanionWorld = player.getWorld().getName();
        lastCompanionLocation = player.getLocation().clone();
        AvatarJob job = jobs.start(new AvatarJob(AvatarJob.Kind.FOLLOW, player.getWorld().getName(),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(), player.getName()));
        npc.getNavigator().setPaused(false);
        resetFollowMotion();
        tickFollow(npc);
        persistSoon();
        return job.summary();
    }

    public String say(String message) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        if (message == null || message.isBlank()) {
            return "Nothing to say.";
        }
        markActive();
        String safe = safeAvatarSpeech(message);
        String speaker = displayName(npc);
        String line = speaker + ": " + safe;
        Location origin = npc.getEntity().getLocation();
        for (Player player : origin.getWorld().getPlayers()) {
            if (player.getLocation().distance(origin) <= settings.sayRadius()) {
                player.sendMessage(line);
            }
        }
        plugin.getLogger().info("[avatar] " + line);
        publish("avatar_say", Map.of("channel", "public", "name", speaker, "message", safe));
        return "Said: " + safe;
    }

    public String tell(String playerName, String message) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        if (message == null || message.isBlank()) {
            return "Nothing to say.";
        }
        Player player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) {
            return "Player '" + playerName + "' is not online.";
        }
        markActive();
        String safe = safeAvatarSpeech(message);
        String speaker = displayName(npc);
        String line = speaker + " whispers: " + safe;
        player.sendMessage(line);
        plugin.getLogger().info("[avatar] " + line + " -> " + player.getName());
        publish("avatar_say", Map.of(
                "channel", "private",
                "name", speaker,
                "player", player.getName(),
                "message", safe
        ));
        return "Told " + player.getName() + ": " + safe;
    }

    public boolean onAddressedChat(Player player, String rawMessage) {
        if (player == null || !player.hasPermission("cit2ai.avatar.ask")) {
            return false;
        }
        if (AvatarChatAddressing.isServerBroadcastCommand(rawMessage)) {
            return false;
        }
        NPC npc = npc();
        String name = displayName(npc);
        if (!AvatarChatAddressing.addressedToAvatar(rawMessage, name)) {
            return false;
        }
        if (!canAddress(player)) {
            return false;
        }
        String text = AvatarChatAddressing.stripAddress(rawMessage, name);
        if (plugin.promptGuard() != null) {
            text = plugin.promptGuard().sanitizeUntrusted(text, ScanMode.PLAYER, "avatar-chat");
        }
        if (plugin.inventory() != null) {
            AvatarInventoryService.ChatDisposition disposition = plugin.inventory().considerChat(player, text, rawMessage);
            if (disposition != AvatarInventoryService.ChatDisposition.PASS) {
                markActive();
                return true;
            }
        }
        publishAddressedChat(player, text, rawMessage);
        markActive();
        return true;
    }

    public void publishAddressedChat(Player player, String text, String rawMessage) {
        if (player == null) {
            return;
        }
        Map<String, String> data = new LinkedHashMap<>();
        data.put("player", player.getName());
        data.put("uuid", player.getUniqueId().toString());
        data.put("world", player.getWorld().getName());
        data.put("message", text);
        data.put("raw", plugin.promptGuard() == null
                ? rawMessage
                : plugin.promptGuard().sanitizeUntrusted(rawMessage, ScanMode.PLAYER, "avatar-chat"));
        publish("player_chat", data);
        markActive();
    }

    public void onCompanionQuit(Player player) {
        if (player == null) {
            return;
        }
        AvatarPresence.CompanionMode mode = AvatarPresence.afterQuit(companion, followTarget, player.getUniqueId());
        if (mode != AvatarPresence.CompanionMode.WAITING) {
            return;
        }
        companionWaiting = true;
        NPC npc = npc();
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().cancelNavigation();
            npc.getNavigator().setPaused(true);
        }
        persistSoon();
    }

    public void onCompanionJoin(Player player) {
        if (player == null) {
            return;
        }
        AvatarPresence.CompanionMode mode = AvatarPresence.afterJoin(companion, followTarget, player.getUniqueId());
        if (mode != AvatarPresence.CompanionMode.FOLLOWING) {
            return;
        }
        companionWaiting = false;
        companionName = player.getName();
        NPC npc = requireSpawned();
        if (npc == null) {
            return;
        }
        resumeCompanion(player);
    }

    public void onCompanionWorldChange(Player player) {
        if (!following || followTarget == null || !followTarget.equals(player.getUniqueId())) {
            return;
        }
        String world = player.getWorld().getName();
        if (world.equals(lastCompanionWorld)) {
            return;
        }
        lastCompanionWorld = world;
        lastCompanionLocation = player.getLocation().clone();
        NPC npc = requireSpawned();
        if (!worldGuard.allowed(player.getLocation())) {
            stop("WorldGuard");
            AvatarJob job = jobs.active();
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "WorldGuard");
            }
            return;
        }
        publish("companion_world", Map.of(
                "player", player.getName(),
                "world", world,
                "x", format(player.getLocation().getX()),
                "y", format(player.getLocation().getY()),
                "z", format(player.getLocation().getZ())
        ));
        if (npc != null) {
            catchUp(npc, player);
        }
    }

    public CompletableFuture<String> snap(LocationParser.Target override) {
        markActive();
        NPC npc = npc();
        Location pose;
        if (override != null && override.hasPosition()) {
            World world = Bukkit.getWorld(LocationParser.normalizeWorld(override.world(), currentWorldName()));
            if (world == null) {
                return CompletableFuture.completedFuture("Unknown world for snapshot.");
            }
            float yaw = override.yaw() == null ? 0f : override.yaw();
            float pitch = override.pitch() == null ? 0f : override.pitch();
            pose = new Location(world, override.x(), override.y(), override.z(), yaw, pitch);
        } else {
            if (npc == null || !npc.isSpawned()) {
                return CompletableFuture.completedFuture("Avatar is not spawned. Pass world x y z yaw pitch to snap from a camera pose.");
            }
            pose = eyeLocation(npc);
        }
        holdTickets(pose);
        return snapshots.capture(pose);
    }

    public String stop(String reason) {
        NPC npc = npc();
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().cancelNavigation();
        }
        motionEpoch++;
        if (!applyingPlan) {
            following = false;
            companion = false;
            followTarget = null;
            companionWaiting = false;
            companionName = "";
        }
        moveTarget = null;
        moveChunkReady = false;
        catchUpPending = false;
        resetFollowMotion();
        jobs.cancelActive(reason == null ? "stopped" : reason);
        if (!applyingPlan) {
            persistSoon();
        }
        return "Avatar stopped.";
    }

    public String jobStatus(String id) {
        return jobs.find(id).map(AvatarJob::summary).orElse("Unknown job.");
    }

    public void tick() {
        NPC npc = npc();
        boolean spawned = npc != null && npc.isSpawned() && npc.getEntity() != null;
        if (!spawned) {
            boolean active = recentlyActive();
            if (AvatarPresence.shouldRespawn(
                    lastSpawned,
                    settings.persist(),
                    npc != null,
                    false,
                    settings.keepLoaded(),
                    active
            )) {
                tryRespawn(npc);
                return;
            }
            if (ticketsHeld) {
                tickets.releaseAll();
                ticketsHeld = false;
            }
            return;
        }
        unexpectedDespawnLogged = false;
        spawnPending = false;
        applySafety(npc);
        Location location = npc.getEntity().getLocation();
        if (!worldGuard.allowed(location)) {
            stop("WorldGuard blocked the avatar");
            AvatarJob job = jobs.active();
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "WorldGuard");
            }
        }
        tickFollow(npc);
        tickMove(npc);
        tickCompanionEvents(npc);
        boolean active = isActive(npc);
        if (AvatarPresence.holdChunkTickets(lastSpawned, settings.persist(), settings.keepLoaded(), active)) {
            holdTickets(location);
        } else if (ticketsHeld) {
            tickets.releaseAll();
            ticketsHeld = false;
        }
        if (System.currentTimeMillis() - lastPersistMs > 15_000L) {
            persistSoon();
        }
    }

    public void shutdown() {
        persist(lastSpawned || (npc() != null && npc().isSpawned()), true);
        NPC npc = npc();
        if (npc != null) {
            npc.data().setPersistent(NPC.Metadata.KEEP_CHUNK_LOADED, false);
        }
        tickets.releaseAll();
        ticketsHeld = false;
        snapshots.close();
    }

    public boolean isAvatar(NPC npc) {
        return npc != null && npc.hasTrait(AvatarTrait.class);
    }

    public boolean isAvatar(Entity entity) {
        if (entity == null || !CitizensAPI.getNPCRegistry().isNPC(entity)) {
            return false;
        }
        return isAvatar(CitizensAPI.getNPCRegistry().getNPC(entity));
    }

    public NPC npc() {
        if (npcId != null) {
            NPC byUuid = CitizensAPI.getNPCRegistry().getByUniqueId(npcId);
            if (byUuid != null) {
                return byUuid;
            }
        }
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (npc.hasTrait(AvatarTrait.class)) {
                npcId = npc.getUniqueId();
                return npc;
            }
        }
        return null;
    }

    public Location eyeLocation(NPC npc) {
        Entity entity = npc.getEntity();
        if (entity instanceof LivingEntity living) {
            return living.getEyeLocation();
        }
        Location location = entity != null ? entity.getLocation() : npc.getStoredLocation();
        return location.clone().add(0.0, 1.62, 0.0);
    }

    private String startMove(Location target, boolean fly) {
        NPC npc = requireSpawned();
        if (npc == null) {
            return "Avatar is not spawned.";
        }
        if (target == null || target.getWorld() == null) {
            return "Unknown destination.";
        }
        if (npc.getEntity().getWorld() != target.getWorld()) {
            return "Walk and fly stay in the current world. Use tp for cross-world travel.";
        }
        if (!worldGuard.allowed(target)) {
            return "WorldGuard blocked the avatar from entering that location.";
        }
        stop(fly ? "fly" : "walk");
        markActive();
        flying = fly;
        npc.setFlyable(fly);
        configureNavigator(npc, fly);
        holdTickets(npc.getEntity().getLocation());
        AvatarJob job = jobs.start(new AvatarJob(
                fly ? AvatarJob.Kind.FLY : AvatarJob.Kind.WALK,
                target.getWorld().getName(),
                target.getX(),
                target.getY(),
                target.getZ(),
                null
        ));
        moveTarget = target.clone();
        moveChunkReady = false;
        loadChunkThen(target, () -> {
            NPC current = npc();
            if (current == null || !current.isSpawned()) {
                if (lastSpawned && settings.persist()) {
                    return;
                }
                job.transition(AvatarJob.Status.FAILED, "avatar missing");
                moveTarget = null;
                moveChunkReady = false;
                return;
            }
            current.getNavigator().setPaused(false);
            current.getNavigator().setTarget(target);
            moveChunkReady = true;
        }, () -> {
            job.transition(AvatarJob.Status.BLOCKED, "destination chunk is not generated");
            moveTarget = null;
            moveChunkReady = false;
        }, job);
        return job.summary();
    }

    private void tickMove(NPC npc) {
        AvatarJob job = jobs.active();
        if (job == null || job.status().terminal() || moveTarget == null) {
            return;
        }
        if (job.kind() != AvatarJob.Kind.WALK && job.kind() != AvatarJob.Kind.FLY) {
            return;
        }
        Location current = npc.getEntity().getLocation();
        if (current.getWorld() == moveTarget.getWorld()
                && current.distance(moveTarget) <= settings.arriveDistance()) {
            npc.getNavigator().cancelNavigation();
            job.transition(AvatarJob.Status.ARRIVED, "arrived");
            moveTarget = null;
            persistSoon();
            return;
        }
        long age = System.currentTimeMillis() - job.createdAt().toEpochMilli();
        if (age > settings.moveTimeoutSeconds() * 1000L) {
            npc.getNavigator().cancelNavigation();
            job.transition(AvatarJob.Status.TIMED_OUT, "timed out");
            moveTarget = null;
            return;
        }
        if (!moveChunkReady) {
            return;
        }
        if (!npc.getNavigator().isNavigating() && age > 1500L) {
            job.transition(AvatarJob.Status.BLOCKED, "path blocked or cancelled");
            moveTarget = null;
            moveChunkReady = false;
        }
    }

    private void tickFollow(NPC npc) {
        if (!following) {
            return;
        }
        Player player = followTarget == null ? null : Bukkit.getPlayer(followTarget);
        AvatarJob job = jobs.active();
        if (player == null || !player.isOnline()) {
            if (companion) {
                companionWaiting = true;
                npc.getNavigator().cancelNavigation();
                npc.getNavigator().setPaused(true);
                return;
            }
            following = false;
            companion = false;
            followTarget = null;
            companionName = "";
            stallWatch.reset();
            npc.getNavigator().cancelNavigation();
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "followed player left");
            }
            return;
        }
        companionWaiting = false;
        if (!worldGuard.allowed(player.getLocation())) {
            stop("WorldGuard");
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "WorldGuard");
            }
            return;
        }
        boolean sameWorld = npc.getEntity().getWorld() == player.getWorld();
        double distance = sameWorld ? npc.getEntity().getLocation().distance(player.getLocation()) : Double.MAX_VALUE;
        followRefreshCounter++;
        double catchUpDistance = companion
                ? companionSettings.catchUpDistance()
                : CompanionMath.followCatchUpDistance(
                        companionSettings.followCatchUpDistance(),
                        companionSettings.catchUpDistance()
                );
        CompanionMath.FollowStance next = CompanionMath.followStance(
                distance,
                sameWorld,
                companionSettings.spacing(),
                catchUpDistance,
                followStance
        );
        if (companion) {
            applyCompanionStance(npc, player, next);
        } else {
            applyFollowStance(npc, player, next);
        }
        if (next != CompanionMath.FollowStance.CATCH_UP) {
            recoverFollowStall(npc, player, distance, sameWorld);
        }
        markActive();
    }

    private void applyCompanionStance(NPC npc, Player player, CompanionMath.FollowStance next) {
        if (next == CompanionMath.FollowStance.CATCH_UP) {
            followStance = next;
            stallWatch.reset();
            catchUp(npc, player);
            return;
        }
        if (next == CompanionMath.FollowStance.HOLD) {
            holdAndLook(npc, player);
            followStance = next;
            stallWatch.reset();
            return;
        }
        boolean entering = followStance != next;
        followStance = next;
        if (next == CompanionMath.FollowStance.STEP_BACK && inDoorway(player.getLocation())) {
            navigateToStand(npc, player, asideLocation(player), entering);
            return;
        }
        navigateToStand(npc, player, standLocation(player), entering);
    }

    private void applyFollowStance(NPC npc, Player player, CompanionMath.FollowStance next) {
        if (next == CompanionMath.FollowStance.CATCH_UP) {
            followStance = next;
            stallWatch.reset();
            catchUp(npc, player);
            return;
        }
        if (next == CompanionMath.FollowStance.HOLD) {
            holdAndLook(npc, player);
            followStance = next;
            stallWatch.reset();
            return;
        }
        boolean entering = followStance != next;
        followStance = next;
        if (next == CompanionMath.FollowStance.STEP_BACK) {
            if (inDoorway(player.getLocation())) {
                navigateToStand(npc, player, asideLocation(player), entering);
            } else {
                navigateToStand(npc, player, standLocation(player), entering);
            }
            return;
        }
        navigateToPlayer(npc, player, entering);
    }

    private void holdAndLook(NPC npc, Player player) {
        if (npc.getNavigator().isNavigating() || followStance != CompanionMath.FollowStance.HOLD) {
            npc.getNavigator().cancelNavigation();
        }
        npc.getNavigator().setPaused(true);
        lookAtPlayer(npc, player);
    }

    private void navigateToStand(NPC npc, Player player, Location stand, boolean force) {
        configureStandNavigator(npc, player);
        CompanionMath.Point previous = lastFollowStand == null
                ? null
                : new CompanionMath.Point(lastFollowStand.getX(), lastFollowStand.getY(), lastFollowStand.getZ());
        CompanionMath.Point next = new CompanionMath.Point(stand.getX(), stand.getY(), stand.getZ());
        boolean moved = lastFollowStand == null
                || lastFollowStand.getWorld() != stand.getWorld()
                || CompanionMath.targetMoved(previous, next);
        if (force || moved || (!npc.getNavigator().isNavigating() && followRefreshDue())) {
            npc.getNavigator().setPaused(false);
            npc.getNavigator().setTarget(stand);
            lastFollowStand = stand.clone();
            lastFollowPathMs = System.currentTimeMillis();
        }
    }

    private void navigateToPlayer(NPC npc, Player player, boolean force) {
        configureFollowNavigator(npc, player);
        boolean targetingPlayer = npc.getNavigator().getEntityTarget() != null
                && npc.getNavigator().getEntityTarget().getTarget() == player;
        if (force || !targetingPlayer || (!npc.getNavigator().isNavigating() && followRefreshDue())) {
            npc.getNavigator().setPaused(false);
            npc.getNavigator().setTarget(player, false);
            lastFollowPathMs = System.currentTimeMillis();
        }
        lastFollowStand = player.getLocation().clone();
    }

    private void configureFollowNavigator(NPC npc, Player player) {
        applyFollowParameters(npc, player, CompanionMath.followMargin(companionSettings.spacing()));
    }

    private void configureStandNavigator(NPC npc, Player player) {
        applyFollowParameters(npc, player, standMargin());
    }

    private void applyFollowParameters(NPC npc, Player player, double margin) {
        NavigatorParameters parameters = npc.getNavigator().getDefaultParameters();
        double safeMargin = Math.max(margin, 0.5);
        parameters.distanceMargin(safeMargin);
        parameters.pathDistanceMargin(safeMargin);
        parameters.speedModifier(
                CompanionMath.paceModifier(player.isSprinting(), flying, settings.walkSpeed(), settings.flySpeed())
        );
        parameters.range(256f);
        parameters.destinationTeleportMargin(-1);
    }

    private double standMargin() {
        return Math.max(settings.arriveDistance(), 0.5);
    }

    private void lookAtPlayer(NPC npc, Player player) {
        if (player == null || npc.getEntity() == null) {
            return;
        }
        npc.faceLocation(player.getEyeLocation());
    }

    private boolean followRefreshDue() {
        int period = Math.max(1, settings.followRefreshTicks() / 5);
        return followRefreshCounter % period == 0;
    }

    private void resetFollowMotion() {
        followStance = null;
        lastFollowStand = null;
        followRefreshCounter = 0;
        lastFollowPathMs = 0L;
        followPathIdleSinceMs = 0L;
        stallWatch.reset();
    }

    private void recoverFollowStall(NPC npc, Player player, double distance, boolean sameWorld) {
        if (catchUpPending || followStance == CompanionMath.FollowStance.HOLD
                || followStance == CompanionMath.FollowStance.CATCH_UP) {
            return;
        }
        if (!sameWorld) {
            stallWatch.reset();
            catchUp(npc, player);
            return;
        }
        Location avatarLoc = npc.getEntity().getLocation();
        CompanionMath.Point avatar = new CompanionMath.Point(avatarLoc.getX(), avatarLoc.getY(), avatarLoc.getZ());
        boolean stillFar = FollowStallWatch.stillFar(distance, companionSettings.spacing());
        long now = System.currentTimeMillis();
        boolean navigating = npc.getNavigator().isNavigating();
        boolean paused = npc.getNavigator().isPaused();
        if (!stillFar || navigating || paused) {
            followPathIdleSinceMs = 0L;
        } else if (followPathIdleSinceMs <= 0L) {
            followPathIdleSinceMs = now;
        }
        long idleMs = followPathIdleSinceMs <= 0L ? 0L : now - followPathIdleSinceMs;
        boolean pathFailed = stillFar && FollowStallWatch.pathFailed(navigating, paused, idleMs);
        FollowStallWatch.Action action = stallWatch.update(
                avatar,
                distance,
                stillFar,
                pathFailed,
                now,
                companionSettings.stallMs()
        );
        if (action == FollowStallWatch.Action.NONE) {
            return;
        }
        if (action == FollowStallWatch.Action.RETRY_PATH) {
            retryFollowPath(npc, player);
            return;
        }
        if (!catchUp(npc, player)) {
            return;
        }
        plugin.getLogger().info("[avatar] follow stuck player=" + player.getName()
                + " distance=" + format(distance) + "; catching up");
        publish("follow_stuck", Map.of(
                "player", player.getName(),
                "mode", companion ? "companion" : "follow",
                "world", player.getWorld().getName(),
                "distance", format(distance)
        ));
        stallWatch.reset();
    }

    private void retryFollowPath(NPC npc, Player player) {
        npc.getNavigator().cancelNavigation();
        npc.getNavigator().setPaused(false);
        lastFollowStand = null;
        followPathIdleSinceMs = 0L;
        if (companion || followStance == CompanionMath.FollowStance.STEP_BACK) {
            Location stand = followStance == CompanionMath.FollowStance.STEP_BACK && inDoorway(player.getLocation())
                    ? asideLocation(player)
                    : standLocation(player);
            navigateToStand(npc, player, stand, true);
            return;
        }
        navigateToPlayer(npc, player, true);
    }

    private boolean catchUp(NPC npc, Player player) {
        if (catchUpPending || System.currentTimeMillis() < catchUpRetryAfterMs) {
            return false;
        }
        if (!worldGuard.allowed(player.getLocation())) {
            return false;
        }
        Location dest = standLocation(player);
        if (!worldGuard.allowed(dest)) {
            return false;
        }
        catchUpPending = true;
        holdTickets(dest);
        loadChunkThen(dest, () -> {
            catchUpPending = false;
            NPC current = npc();
            if (current == null || !current.isSpawned()) {
                return;
            }
            teleportLoaded(current, dest);
            applyLook(current, player.getLocation().getYaw(), 0f);
            resetFollowMotion();
            publish("companion_catch_up", Map.of(
                    "player", player.getName(),
                    "world", dest.getWorld().getName(),
                    "x", format(dest.getX()),
                    "y", format(dest.getY()),
                    "z", format(dest.getZ())
            ));
        }, () -> {
            catchUpPending = false;
            catchUpRetryAfterMs = System.currentTimeMillis() + 2000L;
        }, jobs.active());
        return true;
    }

    private Location standLocation(Player player) {
        Location loc = player.getLocation();
        CompanionMath.Point stand = CompanionMath.standBehind(
                new CompanionMath.Point(loc.getX(), loc.getY(), loc.getZ()),
                loc.getYaw(),
                companionSettings.spacing()
        );
        Location target = new Location(loc.getWorld(), stand.x(), stand.y(), stand.z(), loc.getYaw(), 0f);
        if (inDoorway(target) || inDoorway(loc)) {
            CompanionMath.Point aside = CompanionMath.stepAside(
                    new CompanionMath.Point(loc.getX(), loc.getY(), loc.getZ()),
                    loc.getYaw(),
                    1.6
            );
            target = new Location(loc.getWorld(), aside.x(), aside.y(), aside.z(), loc.getYaw(), 0f);
        }
        return target;
    }

    private Location asideLocation(Player player) {
        Location loc = player.getLocation();
        CompanionMath.Point aside = CompanionMath.stepAside(
                new CompanionMath.Point(loc.getX(), loc.getY(), loc.getZ()),
                loc.getYaw(),
                1.8
        );
        return new Location(loc.getWorld(), aside.x(), aside.y(), aside.z());
    }

    private boolean inDoorway(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        Block feet = location.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        return isDoorLike(feet.getType()) || isDoorLike(head.getType())
                || isDoorLike(feet.getRelative(1, 0, 0).getType())
                || isDoorLike(feet.getRelative(-1, 0, 0).getType())
                || isDoorLike(feet.getRelative(0, 0, 1).getType())
                || isDoorLike(feet.getRelative(0, 0, -1).getType());
    }

    private static boolean isDoorLike(Material material) {
        if (material == null) {
            return false;
        }
        String name = material.name();
        return name.endsWith("_DOOR") || name.endsWith("_FENCE_GATE") || name.endsWith("_TRAPDOOR")
                || name.equals("IRON_DOOR");
    }

    private void tickCompanionEvents(NPC npc) {
        if (!companion) {
            return;
        }
        Player player = followTarget == null ? null : Bukkit.getPlayer(followTarget);
        if (player == null || !player.isOnline()) {
            return;
        }
        long now = System.currentTimeMillis();
        Location current = player.getLocation();
        boolean worldChanged = lastCompanionWorld != null && !lastCompanionWorld.equals(current.getWorld().getName());
        boolean moved = lastCompanionLocation == null
                || lastCompanionLocation.getWorld() != current.getWorld()
                || lastCompanionLocation.distanceSquared(current) >= 9.0;
        if (worldChanged) {
            onCompanionWorldChange(player);
        } else if (moved && now - lastLocationEventMs >= companionSettings.locationEventTicks() * 50L) {
            publish("companion_location", Map.of(
                    "player", player.getName(),
                    "world", current.getWorld().getName(),
                    "x", format(current.getX()),
                    "y", format(current.getY()),
                    "z", format(current.getZ()),
                    "yaw", format(current.getYaw()),
                    "pitch", format(current.getPitch())
            ));
            lastLocationEventMs = now;
        }
        lastCompanionWorld = current.getWorld().getName();
        lastCompanionLocation = current.clone();
        if (now - lastHostileScanMs >= companionSettings.hostileScanTicks() * 50L) {
            scanHostiles(player);
            lastHostileScanMs = now;
        }
    }

    private void scanHostiles(Player player) {
        List<String> names = new ArrayList<>();
        for (Entity entity : player.getNearbyEntities(
                companionSettings.hostileRadius(),
                companionSettings.hostileRadius(),
                companionSettings.hostileRadius()
        )) {
            if (entity instanceof Monster) {
                names.add(entity.getType().name().toLowerCase(Locale.ROOT));
            }
        }
        if (names.isEmpty()) {
            return;
        }
        publish("nearby_hostile", Map.of(
                "player", player.getName(),
                "world", player.getWorld().getName(),
                "count", Integer.toString(names.size()),
                "types", String.join(",", names.stream().distinct().toList())
        ));
    }

    private void publish(String type, Map<String, String> data) {
        events.publish(type, data);
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private ChunkLoad spawnAt(Location location, String name, UUID existingId, boolean fly) {
        NPC npc = existingId == null ? null : CitizensAPI.getNPCRegistry().getByUniqueId(existingId);
        if (npc == null) {
            npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, name);
        } else if (name != null && !name.isBlank() && !name.equals(npc.getName())) {
            npc.setName(name);
        }
        spawnedName = AvatarNames.resolveSpawnName(name, npc.getName(), settings.defaultName());
        persistedName = spawnedName;
        npc.getOrAddTrait(AvatarTrait.class);
        applySafety(npc);
        applySkin(npc);
        npcId = npc.getUniqueId();
        lastSpawned = true;
        flying = fly;
        npc.setFlyable(fly);
        holdTickets(location);
        Location spawn = location.clone();
        spawnPending = true;
        respawnRetryAfterMs = System.currentTimeMillis() + 2000L;
        ChunkLoad ready = loadChunkThen(spawn, () -> {
            spawnPending = false;
            NPC current = npc();
            if (current == null) {
                return;
            }
            if (current.isSpawned()) {
                teleportLoaded(current, spawn);
            } else {
                current.spawn(spawn);
            }
            applySafety(current);
            applySkin(current);
            applyLook(current, spawn.getYaw(), spawn.getPitch());
            persistSoon();
        }, () -> {
            spawnPending = false;
            plugin.getLogger().warning("Avatar spawn chunk is not generated at " + spawn);
        }, null);
        markActive();
        return ready;
    }

    private ChunkLoad relocate(Location location) {
        holdTickets(location);
        Location dest = location.clone();
        return loadChunkThen(dest, () -> {
            NPC current = npc();
            if (current == null) {
                return;
            }
            lastSpawned = true;
            teleportLoaded(current, dest);
            applySafety(current);
            applyLook(current, dest.getYaw(), dest.getPitch());
            persistSoon();
        }, () -> plugin.getLogger().warning("Avatar spawn chunk is not generated at " + dest), null);
    }

    private static String pendingAt(String prefix, Location location) {
        return String.format(Locale.ROOT,
                "%s at world=%s x=%.3f y=%.3f z=%.3f",
                prefix,
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ());
    }

    private void teleportLoaded(NPC npc, Location target) {
        if (!npc.isSpawned()) {
            npc.spawn(target);
            return;
        }
        npc.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    private void applyLook(NPC npc, float yaw, float pitch) {
        if (npc.getEntity() == null) {
            return;
        }
        npc.getEntity().setRotation(yaw, pitch);
        Location facing = npc.getEntity().getLocation().clone();
        facing.setYaw(yaw);
        facing.setPitch(pitch);
        CameraMath.Vec3 dir = CameraMath.lookDirection(yaw, pitch);
        npc.faceLocation(facing.clone().add(dir.x() * 4.0, dir.y() * 4.0, dir.z() * 4.0));
        npc.getEntity().setRotation(yaw, pitch);
    }

    private void applySafety(NPC npc) {
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.PICKUP_ITEMS, false);
        npc.data().setPersistent(NPC.Metadata.DROPS_ITEMS, false);
        npc.data().setPersistent(NPC.Metadata.DAMAGE_OTHERS, false);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        npc.data().setPersistent(NPC.Metadata.FLUID_PUSHABLE, false);
        npc.data().setPersistent(
                NPC.Metadata.KEEP_CHUNK_LOADED,
                AvatarPresence.keepCitizensChunkLoaded(settings.persist(), settings.keepLoaded())
        );
        npc.data().setPersistent(NPC.Metadata.DISABLE_DEFAULT_STUCK_ACTION, true);
        npc.data().setPersistent(NPC.Metadata.REMOVE_FROM_TABLIST, true);
        npc.data().setPersistent(NPC.Metadata.PATHFINDER_OPEN_DOORS, false);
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
        configureNavigator(npc, flying);
    }

    private void configureNavigator(NPC npc, boolean fly) {
        Navigator navigator = npc.getNavigator();
        NavigatorParameters parameters = navigator.getDefaultParameters();
        parameters.stuckAction(null);
        double margin = following && !companion && followStance != CompanionMath.FollowStance.STEP_BACK
                ? CompanionMath.followMargin(companionSettings.spacing())
                : standMargin();
        parameters.distanceMargin(margin);
        parameters.pathDistanceMargin(margin);
        parameters.range(256f);
        parameters.speedModifier((float) (fly ? settings.flySpeed() : settings.walkSpeed()));
        parameters.stationaryTicks(80);
        parameters.destinationTeleportMargin(-1);
    }

    private ChunkLoad loadChunkThen(Location location, Runnable onLoaded, Runnable onMissing, AvatarJob job) {
        World world = location.getWorld();
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        long epoch = motionEpoch;
        if (!world.isChunkGenerated(chunkX, chunkZ)) {
            onMissing.run();
            return ChunkLoad.MISSING;
        }
        if (world.isChunkLoaded(chunkX, chunkZ)) {
            runLoaded(world, chunkX, chunkZ, epoch, job, onLoaded);
            return ChunkLoad.READY;
        }
        world.getChunkAtAsync(chunkX, chunkZ, false).whenComplete((chunk, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!stillCurrent(epoch, job)) {
                        return;
                    }
                    if (error != null || chunk == null) {
                        onMissing.run();
                        return;
                    }
                    runLoaded(world, chunkX, chunkZ, epoch, job, onLoaded);
                }));
        return ChunkLoad.PENDING;
    }

    private void runLoaded(World world, int chunkX, int chunkZ, long epoch, AvatarJob job, Runnable onLoaded) {
        if (!stillCurrent(epoch, job)) {
            return;
        }
        tickets.pinChunk(world, chunkX, chunkZ);
        ticketsHeld = true;
        try {
            onLoaded.run();
        } finally {
            tickets.unpinChunk(world, chunkX, chunkZ);
        }
    }

    private boolean stillCurrent(long epoch, AvatarJob job) {
        if (epoch != motionEpoch) {
            return false;
        }
        return job == null || !job.status().terminal();
    }

    private enum ChunkLoad {
        READY,
        PENDING,
        MISSING
    }

    private void holdTickets(Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        tickets.update(location.getWorld(), location.getBlockX(), location.getBlockZ(), settings.chunkTicketRadius());
        ticketsHeld = true;
    }

    private boolean isActive(NPC npc) {
        if (recentlyActive()) {
            return true;
        }
        return npc.getNavigator().isNavigating();
    }

    private boolean recentlyActive() {
        if ((following && !companionWaiting) || moveTarget != null) {
            return true;
        }
        AvatarJob job = jobs.active();
        if (job != null && !job.status().terminal()
                && !(companionWaiting && job.kind() == AvatarJob.Kind.FOLLOW)) {
            return true;
        }
        return System.currentTimeMillis() - lastActiveMs < settings.idleSeconds() * 1000L;
    }

    private void tryRespawn(NPC npc) {
        if (npc == null) {
            return;
        }
        Location stored = npc.getStoredLocation();
        if (stored != null && stored.getWorld() != null) {
            holdTickets(stored);
        }
        long now = System.currentTimeMillis();
        if (spawnPending && now < respawnRetryAfterMs) {
            return;
        }
        if (now < respawnRetryAfterMs) {
            return;
        }
        if (stored == null || stored.getWorld() == null) {
            respawnRetryAfterMs = now + 2000L;
            return;
        }
        if (!unexpectedDespawnLogged) {
            plugin.getLogger().info("Avatar despawned unexpectedly; respawning at stored location.");
            unexpectedDespawnLogged = true;
        }
        respawnRetryAfterMs = now + 2000L;
        spawnPending = true;
        applySafety(npc);
        Location spawn = stored.clone();
        loadChunkThen(spawn, () -> {
            spawnPending = false;
            NPC current = npc();
            if (current == null || !lastSpawned) {
                return;
            }
            if (!current.isSpawned()) {
                current.spawn(spawn);
            }
            applySafety(current);
            applySkin(current);
            applyLook(current, spawn.getYaw(), spawn.getPitch());
            resumeMotionAfterRespawn(current);
            persistSoon();
        }, () -> {
            spawnPending = false;
            plugin.getLogger().warning("Avatar respawn chunk is not generated at " + spawn);
        }, null);
    }

    private void resumeMotionAfterRespawn(NPC npc) {
        if (npc == null || !npc.isSpawned()) {
            return;
        }
        if (following && companionWaiting) {
            npc.getNavigator().cancelNavigation();
            npc.getNavigator().setPaused(true);
            return;
        }
        if (following && followTarget != null) {
            Player player = Bukkit.getPlayer(followTarget);
            if (player != null && player.isOnline()) {
                npc.getNavigator().setPaused(false);
                tickFollow(npc);
                return;
            }
        }
        if (moveTarget == null) {
            return;
        }
        moveChunkReady = false;
        Location dest = moveTarget.clone();
        npc.setFlyable(flying);
        configureNavigator(npc, flying);
        loadChunkThen(dest, () -> {
            NPC current = npc();
            if (current == null || !current.isSpawned() || moveTarget == null) {
                return;
            }
            current.getNavigator().setPaused(false);
            current.getNavigator().setTarget(moveTarget);
            moveChunkReady = true;
        }, () -> {
            AvatarJob job = jobs.active();
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "destination chunk is not generated");
            }
            moveTarget = null;
            moveChunkReady = false;
        }, jobs.active());
    }

    private void markActive() {
        lastActiveMs = System.currentTimeMillis();
    }

    private NPC requireSpawned() {
        NPC npc = npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return null;
        }
        return npc;
    }

    private String currentWorldName() {
        NPC npc = npc();
        if (npc != null && npc.isSpawned() && npc.getEntity() != null) {
            return npc.getEntity().getWorld().getName();
        }
        if (!settings.defaultWorld().isBlank()) {
            return settings.defaultWorld();
        }
        return Bukkit.getWorlds().isEmpty() ? "world" : Bukkit.getWorlds().getFirst().getName();
    }

    public Location resolveLocation(LocationParser.Target target, boolean eyeHeight) {
        String worldName = LocationParser.normalizeWorld(target.world(), currentWorldName());
        World world = Bukkit.getWorld(worldName);
        if (world == null || !target.hasPosition()) {
            return null;
        }
        float yaw = target.yaw() == null ? 0f : target.yaw();
        float pitch = target.pitch() == null ? 0f : target.pitch();
        double y = target.y();
        return new Location(world, target.x(), y, target.z(), yaw, pitch);
    }

    private void persistSoon() {
        lastPersistMs = System.currentTimeMillis();
        persist(lastSpawned || (npc() != null && npc().isSpawned()), false);
    }

    private void persist(boolean spawned, boolean sync) {
        if (!settings.persist() || store == null || (!sync && !plugin.storageReady())) {
            return;
        }
        NPC npc = npc();
        Location location = null;
        String name = displayName(npc);
        int numeric = -1;
        UUID id = npcId;
        float yaw = 0f;
        float pitch = 0f;
        if (npc != null) {
            id = npc.getUniqueId();
            numeric = npc.getId();
            if (npc.getName() != null && !npc.getName().isBlank()) {
                name = npc.getName();
                spawnedName = name;
                persistedName = name;
            } else {
                name = displayName(npc);
            }
            location = npc.isSpawned() && npc.getEntity() != null ? npc.getEntity().getLocation() : npc.getStoredLocation();
            if (location != null) {
                yaw = location.getYaw();
                pitch = location.getPitch();
            }
        }
        if (location == null || location.getWorld() == null) {
            if (!spawned) {
                AvatarState state = stateSnapshot(id, numeric, name, "", 0, 0, 0, 0, 0, false);
                saveState(state, sync);
            }
            return;
        }
        AvatarState state = stateSnapshot(
                id,
                numeric,
                name,
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ(),
                yaw,
                pitch,
                spawned
        );
        saveState(state, sync);
    }

    private AvatarState stateSnapshot(
            UUID id,
            int numeric,
            String name,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean spawned
    ) {
        return new AvatarState(
                id,
                numeric,
                name,
                world,
                x,
                y,
                z,
                yaw,
                pitch,
                flying,
                spawned,
                System.currentTimeMillis(),
                companion && followTarget != null,
                followTarget,
                companionName,
                currentSkin == null ? AvatarSkin.defaults() : currentSkin
        );
    }

    private String displayName(NPC npc) {
        return AvatarNames.displayName(
                spawnedName,
                npc == null ? null : npc.getName(),
                persistedName,
                settings.defaultName()
        );
    }

    private String safeAvatarSpeech(String message) {
        String trimmed = message == null ? "" : message.trim();
        if (plugin.promptGuard() == null) {
            return trimmed;
        }
        return plugin.promptGuard().filterOutput(trimmed);
    }

    private void saveState(AvatarState state, boolean sync) {
        if (sync) {
            try {
                store.save(state);
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("Failed to save avatar state: " + ex.getMessage());
            }
            return;
        }
        plugin.storageRunLogged("save avatar state", () -> store.save(state));
    }

    private String applyPlan(AvatarPresence.Plan plan, boolean fromReload) {
        if (plan == null || !plan.restore()) {
            return "No saved avatar state to restore.";
        }
        World world = Bukkit.getWorld(plan.world());
        if (world == null) {
            plugin.getLogger().warning("Saved avatar world '" + plan.world() + "' is not loaded.");
            return "Saved avatar world '" + plan.world() + "' is not loaded.";
        }
        applyingPlan = true;
        try {
            stop(fromReload ? "reload" : "restore");
            persistedName = plan.name();
            spawnedName = plan.name();
            currentSkin = plan.skin() == null ? AvatarSkin.defaults() : plan.skin();
            companion = plan.companion();
            followTarget = plan.companionId();
            companionName = plan.companionName() == null ? "" : plan.companionName();
            following = plan.companion();
            companionWaiting = plan.companion() && (followTarget == null || Bukkit.getPlayer(followTarget) == null);
            Location location = new Location(world, plan.x(), plan.y(), plan.z(), plan.yaw(), plan.pitch());
            NPC existing = npc();
            if (fromReload && existing != null && existing.isSpawned()) {
                existing.despawn(DespawnReason.PLUGIN);
            }
            spawnAt(location, plan.name(), restoreNpcId(plan, existing), plan.flying());
            refreshConfiguredSkin();
            if (plan.companion() && followTarget != null) {
                Player target = Bukkit.getPlayer(followTarget);
                if (target != null && target.isOnline()) {
                    resumeCompanion(target);
                } else {
                    companionWaiting = true;
                    NPC npc = npc();
                    if (npc != null && npc.isSpawned()) {
                        npc.getNavigator().cancelNavigation();
                        npc.getNavigator().setPaused(true);
                    }
                }
            }
            persistSoon();
            String verb = fromReload ? "reloaded" : "restored";
            return "Avatar " + verb + " as " + plan.name() + ".";
        } finally {
            applyingPlan = false;
        }
    }

    private UUID restoreNpcId(AvatarPresence.Plan plan, NPC existing) {
        if (plan != null && plan.npcId() != null) {
            return plan.npcId();
        }
        if (existing != null) {
            return existing.getUniqueId();
        }
        return npcId;
    }

    private AvatarState loadStateNow() {
        if (store == null) {
            return null;
        }
        try {
            return store.load().orElse(null);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Unable to load avatar state: " + ex.getMessage());
            return null;
        }
    }

    private void applySkin(NPC npc) {
        AvatarSkinApplier.apply(npc, currentSkin, plugin.getLogger());
    }

    private void resumeMotionAfterSkin() {
        if (!following || companionWaiting || followTarget == null) {
            return;
        }
        Player player = Bukkit.getPlayer(followTarget);
        if (player != null && player.isOnline()) {
            resumeCompanion(player);
        }
    }

    private void resumeCompanion(Player player) {
        if (player == null || !player.isOnline()) {
            companionWaiting = companion;
            return;
        }
        companion = true;
        following = true;
        companionWaiting = false;
        followTarget = player.getUniqueId();
        companionName = player.getName();
        flying = false;
        NPC npc = requireSpawned();
        if (npc == null) {
            return;
        }
        npc.setFlyable(false);
        lastCompanionWorld = player.getWorld().getName();
        lastCompanionLocation = player.getLocation().clone();
        npc.getNavigator().setPaused(false);
        resetFollowMotion();
        markActive();
        tickFollow(npc);
        persistSoon();
    }

    private AvatarSkin skinForReload(AvatarSkin configSkin, AvatarState saved) {
        AvatarSkin chosen = configSkin == null ? AvatarSkin.defaults() : configSkin;
        if (chosen.kind() == AvatarSkin.Kind.PLAYER && saved != null && saved.skin() != null
                && saved.skin().samePlayer(chosen.playerName()) && saved.skin().hasCachedTexture()) {
            return saved.skin();
        }
        if (chosen.kind() == AvatarSkin.Kind.PLAYER && currentSkin.samePlayer(chosen.playerName())
                && currentSkin.hasCachedTexture()) {
            return currentSkin;
        }
        return chosen;
    }

    private void refreshConfiguredSkin() {
        if (currentSkin != null && currentSkin.kind() == AvatarSkin.Kind.PLAYER) {
            refreshPlayerSkin(currentSkin, currentSkin);
        }
    }

    private void refreshPlayerSkin(AvatarSkin requested, AvatarSkin cached) {
        if (requested == null || requested.kind() != AvatarSkin.Kind.PLAYER) {
            return;
        }
        mojangSkins.fetch(requested.playerName()).whenComplete((profile, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    AvatarMojangSkin.Profile fetched = error == null && profile != null ? profile.orElse(null) : null;
                    AvatarSkin resolved = AvatarMojangSkin.resolve(requested, cached, fetched);
                    if (currentSkin == null || currentSkin.kind() != AvatarSkin.Kind.PLAYER
                            || !currentSkin.samePlayer(requested.playerName())) {
                        return;
                    }
                    boolean textureChanged = !currentSkin.hasCachedTexture()
                            || !currentSkin.texture().equals(resolved.texture())
                            || !currentSkin.signature().equals(resolved.signature());
                    currentSkin = resolved;
                    NPC npc = npc();
                    if (npc != null && textureChanged) {
                        applySkin(npc);
                        resumeMotionAfterSkin();
                    }
                    persistSoon();
                    if ((fetched == null || !fetched.complete()) && resolved.hasCachedTexture()) {
                        plugin.getLogger().info("Using cached Mojang skin for " + requested.playerName()
                                + " because the profile lookup did not return a signed texture.");
                    } else if (fetched == null || !fetched.complete()) {
                        plugin.getLogger().warning("Unable to fetch Mojang skin for " + requested.playerName()
                                + " and no cached texture is stored.");
                    }
                }));
    }
}
