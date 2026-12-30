package net.cit2ai.avatar;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.camera.CameraMath;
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

    public AvatarService(Cit2AiPlugin plugin, AvatarSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.companionSettings = AvatarCompanionSettings.from(plugin.getConfig());
        this.abilities = new AvatarAbilities(companionSettings);
        this.events = new AvatarEventBus(companionSettings.eventBuffer());
        this.tickets = new AvatarChunkTickets(plugin);
        this.worldGuard = new WorldGuardGuard(plugin.getLogger());
        this.snapshots = new SnapshotService(plugin, settings);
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
        return companion && following;
    }

    public String companionPlayerName() {
        Player player = followTarget == null ? null : Bukkit.getPlayer(followTarget);
        return player == null ? "" : player.getName();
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
            if (error != null || state == null || state.isEmpty() || !state.get().spawned()) {
                return;
            }
            AvatarState saved = state.get();
            World world = Bukkit.getWorld(saved.world());
            if (world == null) {
                plugin.getLogger().warning("Saved avatar world '" + saved.world() + "' is not loaded.");
                return;
            }
            Location location = new Location(world, saved.x(), saved.y(), saved.z(), saved.yaw(), saved.pitch());
            spawnAt(location, saved.name(), saved.npcId(), saved.flying());
        }));
    }

    public String spawn(Location location, String name) {
        if (location == null || location.getWorld() == null) {
            return "Unknown spawn location.";
        }
        if (!worldGuard.allowed(location)) {
            return "WorldGuard blocked the avatar from entering that location.";
        }
        String npcName = name == null || name.isBlank() ? settings.defaultName() : name.trim();
        NPC existing = npc();
        if (existing != null) {
            teleportLoaded(existing, location);
            applySafety(existing);
            markActive();
            persistSoon();
            return where();
        }
        spawnAt(location, npcName, null, false);
        persistSoon();
        return where();
    }

    public String despawn() {
        stop("despawned");
        NPC npc = npc();
        if (npc != null) {
            npc.despawn(DespawnReason.PLUGIN);
        }
        tickets.releaseAll();
        ticketsHeld = false;
        persist(false);
        return "Avatar despawned.";
    }

    public String where() {
        NPC npc = npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return "Avatar is not spawned.";
        }
        Location eye = eyeLocation(npc);
        return String.format(Locale.ROOT,
                "world=%s x=%.3f y=%.3f z=%.3f yaw=%.2f pitch=%.2f flying=%s tickets=%d",
                eye.getWorld().getName(),
                eye.getX(),
                eye.getY(),
                eye.getZ(),
                eye.getYaw(),
                eye.getPitch(),
                flying,
                tickets.heldCount());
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
        }, () -> job.transition(AvatarJob.Status.BLOCKED, "destination chunk is not generated"));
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
        String player = companionPlayerName();
        stop("companion off");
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
        flying = false;
        npc.setFlyable(false);
        lastCompanionWorld = player.getWorld().getName();
        lastCompanionLocation = player.getLocation().clone();
        AvatarJob job = jobs.start(new AvatarJob(AvatarJob.Kind.FOLLOW, player.getWorld().getName(),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(), player.getName()));
        npc.getNavigator().setPaused(false);
        if (companionMode) {
            navigateCompanion(npc, player);
        } else {
            npc.getNavigator().setTarget(player, false);
        }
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
        String line = npc.getName() + ": " + message.trim();
        Location origin = npc.getEntity().getLocation();
        for (Player player : origin.getWorld().getPlayers()) {
            if (player.getLocation().distance(origin) <= settings.sayRadius()) {
                player.sendMessage(line);
            }
        }
        plugin.getLogger().info("[avatar] " + line);
        publish("avatar_say", Map.of("channel", "public", "message", message.trim()));
        return "Said: " + message.trim();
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
        String line = npc.getName() + " whispers: " + message.trim();
        player.sendMessage(line);
        plugin.getLogger().info("[avatar] " + line + " -> " + player.getName());
        publish("avatar_say", Map.of("channel", "private", "player", player.getName(), "message", message.trim()));
        return "Told " + player.getName() + ": " + message.trim();
    }

    public void onAddressedChat(Player player, String rawMessage) {
        NPC npc = npc();
        String name = npc == null ? settings.defaultName() : npc.getName();
        if (!AvatarChatAddressing.addressedToAvatar(rawMessage, name)) {
            return;
        }
        String text = AvatarChatAddressing.stripAddress(rawMessage, name);
        Map<String, String> data = new LinkedHashMap<>();
        data.put("player", player.getName());
        data.put("uuid", player.getUniqueId().toString());
        data.put("world", player.getWorld().getName());
        data.put("message", text);
        data.put("raw", rawMessage);
        publish("player_chat", data);
        markActive();
    }

    public void onCompanionWorldChange(Player player) {
        if (!companion || followTarget == null || !followTarget.equals(player.getUniqueId())) {
            return;
        }
        NPC npc = requireSpawned();
        publish("companion_world", Map.of(
                "player", player.getName(),
                "world", player.getWorld().getName(),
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
        following = false;
        companion = false;
        followTarget = null;
        moveTarget = null;
        jobs.cancelActive(reason == null ? "stopped" : reason);
        persistSoon();
        return "Avatar stopped.";
    }

    public String jobStatus(String id) {
        return jobs.find(id).map(AvatarJob::summary).orElse("Unknown job.");
    }

    public void tick() {
        NPC npc = npc();
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            if (ticketsHeld) {
                tickets.releaseAll();
                ticketsHeld = false;
            }
            return;
        }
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
        if (active) {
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
        persist(npc() != null && npc().isSpawned());
        tickets.releaseAll();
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
        loadChunkThen(target, () -> {
            NPC current = npc();
            if (current == null || !current.isSpawned()) {
                job.transition(AvatarJob.Status.FAILED, "avatar missing");
                return;
            }
            current.getNavigator().setPaused(false);
            current.getNavigator().setTarget(target);
        }, () -> job.transition(AvatarJob.Status.BLOCKED, "destination chunk is not generated"));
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
        if (!npc.getNavigator().isNavigating() && age > 1500L) {
            job.transition(AvatarJob.Status.BLOCKED, "path blocked or cancelled");
            moveTarget = null;
        }
    }

    private void tickFollow(NPC npc) {
        if (!following) {
            return;
        }
        Player player = followTarget == null ? null : Bukkit.getPlayer(followTarget);
        AvatarJob job = jobs.active();
        if (player == null || !player.isOnline()) {
            following = false;
            companion = false;
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "followed player left");
            }
            return;
        }
        if (!worldGuard.allowed(player.getLocation())) {
            stop("WorldGuard");
            if (job != null) {
                job.transition(AvatarJob.Status.BLOCKED, "WorldGuard");
            }
            return;
        }
        boolean sameWorld = npc.getEntity().getWorld() == player.getWorld();
        double distance = sameWorld ? npc.getEntity().getLocation().distance(player.getLocation()) : Double.MAX_VALUE;
        if (companion) {
            if (CompanionMath.shouldCatchUp(distance, sameWorld, companionSettings.catchUpDistance())) {
                catchUp(npc, player);
            } else if (CompanionMath.tooClose(distance, companionSettings.spacing()) && inDoorway(player.getLocation())) {
                Location aside = asideLocation(player);
                npc.getNavigator().setTarget(aside);
            } else {
                navigateCompanion(npc, player);
            }
            markActive();
            return;
        }
        if (!sameWorld) {
            loadChunkThen(player.getLocation(), () -> teleportLoaded(npc, player.getLocation()), () -> {
            });
            return;
        }
        if (!npc.getNavigator().isNavigating()) {
            npc.getNavigator().setTarget(player, false);
        }
        markActive();
    }

    private void navigateCompanion(NPC npc, Player player) {
        Location stand = standLocation(player);
        npc.getNavigator().getDefaultParameters().speedModifier(
                CompanionMath.paceModifier(player.isSprinting(), flying, settings.walkSpeed(), settings.flySpeed())
        );
        npc.getNavigator().setPaused(false);
        npc.getNavigator().setTarget(stand);
        npc.faceLocation(player.getEyeLocation());
    }

    private void catchUp(NPC npc, Player player) {
        Location dest = standLocation(player);
        if (!worldGuard.allowed(dest)) {
            return;
        }
        holdTickets(dest);
        loadChunkThen(dest, () -> {
            teleportLoaded(npc, dest);
            applyLook(npc, player.getLocation().getYaw(), 0f);
            publish("companion_catch_up", Map.of(
                    "player", player.getName(),
                    "world", dest.getWorld().getName(),
                    "x", format(dest.getX()),
                    "y", format(dest.getY()),
                    "z", format(dest.getZ())
            ));
        }, () -> {
        });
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

    private void spawnAt(Location location, String name, UUID existingId, boolean fly) {
        NPC npc = existingId == null ? null : CitizensAPI.getNPCRegistry().getByUniqueId(existingId);
        if (npc == null) {
            npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, name);
        }
        npc.getOrAddTrait(AvatarTrait.class);
        applySafety(npc);
        npcId = npc.getUniqueId();
        flying = fly;
        npc.setFlyable(fly);
        holdTickets(location);
        Location spawn = location.clone();
        loadChunkThen(spawn, () -> {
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
            applyLook(current, spawn.getYaw(), spawn.getPitch());
            persistSoon();
        }, () -> plugin.getLogger().warning("Avatar spawn chunk is not generated at " + spawn));
        markActive();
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
        npc.data().setPersistent(NPC.Metadata.KEEP_CHUNK_LOADED, false);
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
        parameters.distanceMargin(settings.arriveDistance());
        parameters.range(256f);
        parameters.speedModifier((float) (fly ? settings.flySpeed() : settings.walkSpeed()));
        parameters.stationaryTicks(80);
        parameters.destinationTeleportMargin(-1);
    }

    private void loadChunkThen(Location location, Runnable onLoaded, Runnable onMissing) {
        World world = location.getWorld();
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        if (!world.isChunkGenerated(chunkX, chunkZ)) {
            onMissing.run();
            return;
        }
        world.getChunkAtAsync(chunkX, chunkZ, false).thenAccept(chunk -> {
            if (chunk == null) {
                onMissing.run();
                return;
            }
            world.addPluginChunkTicket(chunkX, chunkZ, plugin);
            onLoaded.run();
        });
    }

    private void holdTickets(Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        tickets.update(location.getWorld(), location.getBlockX(), location.getBlockZ(), settings.chunkTicketRadius());
        ticketsHeld = true;
    }

    private boolean isActive(NPC npc) {
        if (following || moveTarget != null) {
            return true;
        }
        AvatarJob job = jobs.active();
        if (job != null && !job.status().terminal()) {
            return true;
        }
        if (npc.getNavigator().isNavigating()) {
            return true;
        }
        return System.currentTimeMillis() - lastActiveMs < settings.idleSeconds() * 1000L;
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
        persist(npc() != null && npc().isSpawned());
    }

    private void persist(boolean spawned) {
        if (!settings.persist() || store == null || !plugin.storageReady()) {
            return;
        }
        NPC npc = npc();
        Location location = null;
        String name = settings.defaultName();
        int numeric = -1;
        UUID id = npcId;
        float yaw = 0f;
        float pitch = 0f;
        if (npc != null) {
            id = npc.getUniqueId();
            numeric = npc.getId();
            name = npc.getName();
            location = npc.isSpawned() && npc.getEntity() != null ? npc.getEntity().getLocation() : npc.getStoredLocation();
            if (location != null) {
                yaw = location.getYaw();
                pitch = location.getPitch();
            }
        }
        if (location == null || location.getWorld() == null) {
            if (!spawned) {
                AvatarState state = new AvatarState(id, numeric, name, "", 0, 0, 0, 0, 0, flying, false, System.currentTimeMillis());
                plugin.storageRunLogged("save avatar state", () -> store.save(state));
            }
            return;
        }
        AvatarState state = new AvatarState(
                id,
                numeric,
                name,
                location.getWorld().getName(),
                location.getX(),
                location.getY(),
                location.getZ(),
                yaw,
                pitch,
                flying,
                spawned,
                System.currentTimeMillis()
        );
        plugin.storageRunLogged("save avatar state", () -> store.save(state));
    }
}
