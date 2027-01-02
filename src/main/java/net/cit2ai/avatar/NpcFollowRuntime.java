package net.cit2ai.avatar;

import net.citizensnpcs.api.ai.NavigatorParameters;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

/**
 * Shared follow, companion-stance, stall recovery, and catch-up teleport used
 * by the assistant avatar and AI companions.
 */
public final class NpcFollowRuntime {
    public record Tuning(
            double spacing,
            double catchUpDistance,
            long stallMs,
            double walkSpeed,
            double flySpeed,
            double arriveDistance,
            int followRefreshTicks,
            boolean companionStance
    ) {
        public Tuning {
            spacing = spacing <= 0.8 ? 3.0 : spacing;
            catchUpDistance = catchUpDistance <= spacing ? 18.0 : catchUpDistance;
            stallMs = stallMs <= 0L ? FollowStallWatch.DEFAULT_STALL_MS : stallMs;
            walkSpeed = walkSpeed <= 0 ? 1.0 : walkSpeed;
            flySpeed = flySpeed <= 0 ? 1.15 : flySpeed;
            arriveDistance = arriveDistance <= 0 ? 1.6 : arriveDistance;
            followRefreshTicks = Math.max(1, followRefreshTicks);
        }
    }

    public interface Host {
        Plugin plugin();

        NPC npc();

        WorldGuardGuard worldGuard();

        void holdTickets(Location location);

        void pinChunk(World world, int chunkX, int chunkZ);

        void unpinChunk(World world, int chunkX, int chunkZ);

        void onCatchUp(Player player, Location dest);

        void onStuck(Player player, double distance);
    }

    public enum TickResult {
        IDLE,
        FOLLOWING,
        WAITING,
        BLOCKED,
        TARGET_LEFT
    }

    private final Host host;
    private Tuning tuning;
    private CompanionMath.FollowStance followStance;
    private Location lastFollowStand;
    private int followRefreshCounter;
    private final FollowStallWatch stallWatch = new FollowStallWatch();
    private long followPathIdleSinceMs;
    private boolean catchUpPending;
    private long catchUpRetryAfterMs;
    private long motionEpoch;
    private boolean flying;

    public NpcFollowRuntime(Host host, Tuning tuning) {
        this.host = host;
        this.tuning = tuning;
    }

    public void reload(Tuning tuning) {
        this.tuning = tuning;
    }

    public Tuning tuning() {
        return tuning;
    }

    public void setFlying(boolean flying) {
        this.flying = flying;
    }

    public CompanionMath.FollowStance stance() {
        return followStance;
    }

    public void start(NPC npc) {
        resetMotion();
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().setPaused(false);
        }
    }

    public void stop(NPC npc) {
        motionEpoch++;
        catchUpPending = false;
        resetMotion();
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().cancelNavigation();
        }
    }

    public void pauseWaiting(NPC npc) {
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().cancelNavigation();
            npc.getNavigator().setPaused(true);
        }
    }

    public TickResult tick(NPC npc, Player player) {
        if (npc == null || !npc.isSpawned() || npc.getEntity() == null) {
            return TickResult.IDLE;
        }
        if (player == null || !player.isOnline()) {
            return TickResult.WAITING;
        }
        if (!host.worldGuard().allowed(player.getLocation())) {
            stop(npc);
            return TickResult.BLOCKED;
        }
        boolean sameWorld = npc.getEntity().getWorld() == player.getWorld();
        double distance = sameWorld ? npc.getEntity().getLocation().distance(player.getLocation()) : Double.MAX_VALUE;
        followRefreshCounter++;
        CompanionMath.FollowStance next = CompanionMath.followStance(
                distance,
                sameWorld,
                tuning.spacing(),
                tuning.catchUpDistance(),
                followStance
        );
        if (tuning.companionStance()) {
            applyCompanionStance(npc, player, next);
        } else {
            applyFollowStance(npc, player, next);
        }
        if (next != CompanionMath.FollowStance.CATCH_UP) {
            recoverFollowStall(npc, player, distance, sameWorld);
        }
        return TickResult.FOLLOWING;
    }

    public boolean catchUp(NPC npc, Player player) {
        if (npc == null || player == null) {
            return false;
        }
        if (catchUpPending || System.currentTimeMillis() < catchUpRetryAfterMs) {
            return false;
        }
        if (!host.worldGuard().allowed(player.getLocation())) {
            return false;
        }
        Location dest = standLocation(player);
        if (!host.worldGuard().allowed(dest)) {
            return false;
        }
        catchUpPending = true;
        host.holdTickets(dest);
        loadChunkThen(dest, () -> {
            catchUpPending = false;
            NPC current = host.npc();
            if (current == null || !current.isSpawned()) {
                return;
            }
            teleportLoaded(current, dest);
            applyLook(current, player.getLocation().getYaw(), 0f);
            resetMotion();
            host.onCatchUp(player, dest);
        }, () -> {
            catchUpPending = false;
            catchUpRetryAfterMs = System.currentTimeMillis() + 2000L;
        });
        return true;
    }

    public Location standLocation(Player player) {
        Location loc = player.getLocation();
        CompanionMath.Point stand = CompanionMath.standBehind(
                new CompanionMath.Point(loc.getX(), loc.getY(), loc.getZ()),
                loc.getYaw(),
                tuning.spacing()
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
        applyFollowParameters(npc, player, standMargin());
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
        }
    }

    private void navigateToPlayer(NPC npc, Player player, boolean force) {
        applyFollowParameters(npc, player, CompanionMath.followMargin(tuning.spacing()));
        boolean targetingPlayer = npc.getNavigator().getEntityTarget() != null
                && npc.getNavigator().getEntityTarget().getTarget() == player;
        if (force || !targetingPlayer || (!npc.getNavigator().isNavigating() && followRefreshDue())) {
            npc.getNavigator().setPaused(false);
            npc.getNavigator().setTarget(player, false);
        }
        lastFollowStand = player.getLocation().clone();
    }

    private void applyFollowParameters(NPC npc, Player player, double margin) {
        NavigatorParameters parameters = npc.getNavigator().getDefaultParameters();
        double safeMargin = Math.max(margin, 0.5);
        parameters.distanceMargin(safeMargin);
        parameters.pathDistanceMargin(safeMargin);
        parameters.speedModifier(
                CompanionMath.paceModifier(player.isSprinting(), flying, tuning.walkSpeed(), tuning.flySpeed())
        );
        parameters.range(256f);
        parameters.destinationTeleportMargin(-1);
    }

    private double standMargin() {
        return Math.max(tuning.arriveDistance(), 0.5);
    }

    private void lookAtPlayer(NPC npc, Player player) {
        if (player == null || npc.getEntity() == null) {
            return;
        }
        npc.faceLocation(player.getEyeLocation());
    }

    private boolean followRefreshDue() {
        int period = Math.max(1, tuning.followRefreshTicks() / 5);
        return followRefreshCounter % period == 0;
    }

    public void resetMotion() {
        followStance = null;
        lastFollowStand = null;
        followRefreshCounter = 0;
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
        boolean stillFar = FollowStallWatch.stillFar(distance, tuning.spacing());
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
                tuning.stallMs()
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
        host.onStuck(player, distance);
        stallWatch.reset();
    }

    private void retryFollowPath(NPC npc, Player player) {
        npc.getNavigator().cancelNavigation();
        npc.getNavigator().setPaused(false);
        lastFollowStand = null;
        followPathIdleSinceMs = 0L;
        if (tuning.companionStance() || followStance == CompanionMath.FollowStance.STEP_BACK) {
            Location stand = followStance == CompanionMath.FollowStance.STEP_BACK && inDoorway(player.getLocation())
                    ? asideLocation(player)
                    : standLocation(player);
            navigateToStand(npc, player, stand, true);
            return;
        }
        navigateToPlayer(npc, player, true);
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

    static boolean inDoorway(Location location) {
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

    private void loadChunkThen(Location location, Runnable onLoaded, Runnable onMissing) {
        World world = location.getWorld();
        if (world == null) {
            onMissing.run();
            return;
        }
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        long epoch = motionEpoch;
        if (!world.isChunkGenerated(chunkX, chunkZ)) {
            onMissing.run();
            return;
        }
        if (world.isChunkLoaded(chunkX, chunkZ)) {
            runLoaded(world, chunkX, chunkZ, epoch, onLoaded);
            return;
        }
        world.getChunkAtAsync(chunkX, chunkZ, false).whenComplete((chunk, error) ->
                Bukkit.getScheduler().runTask(host.plugin(), () -> {
                    if (epoch != motionEpoch) {
                        return;
                    }
                    if (error != null || chunk == null) {
                        onMissing.run();
                        return;
                    }
                    runLoaded(world, chunkX, chunkZ, epoch, onLoaded);
                }));
    }

    private void runLoaded(World world, int chunkX, int chunkZ, long epoch, Runnable onLoaded) {
        if (epoch != motionEpoch) {
            return;
        }
        host.pinChunk(world, chunkX, chunkZ);
        try {
            onLoaded.run();
        } finally {
            host.unpinChunk(world, chunkX, chunkZ);
        }
    }

    private static void teleportLoaded(NPC npc, Location target) {
        if (!npc.isSpawned()) {
            npc.spawn(target);
            return;
        }
        npc.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    private static void applyLook(NPC npc, float yaw, float pitch) {
        if (npc.getEntity() == null) {
            return;
        }
        npc.getEntity().setRotation(yaw, pitch);
    }
}
