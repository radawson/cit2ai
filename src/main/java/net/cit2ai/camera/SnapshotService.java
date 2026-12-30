package net.cit2ai.camera;

import net.cit2ai.Cit2AiPlugin;
import net.cit2ai.avatar.AvatarSettings;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class SnapshotService {
    private final Cit2AiPlugin plugin;
    private final ExecutorService renderer;
    private AvatarSettings settings;
    private TextureAtlas textures;

    public SnapshotService(Cit2AiPlugin plugin, AvatarSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        AtomicInteger index = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "cit2ai-camera-" + index.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.renderer = Executors.newSingleThreadExecutor(factory);
        this.textures = openTextures();
    }

    public void reload(AvatarSettings settings) {
        this.settings = settings;
        textures.close();
        textures = openTextures();
    }

    public CompletableFuture<String> capture(Location pose) {
        CompletableFuture<String> result = new CompletableFuture<>();
        World world = pose.getWorld();
        if (world == null) {
            result.complete("Unknown world for snapshot.");
            return result;
        }
        int radius = Math.max(1, (int) Math.ceil(settings.cameraMaxDistance() / 16.0) + 1);
        int centerX = pose.getBlockX() >> 4;
        int centerZ = pose.getBlockZ() >> 4;
        List<CompletableFuture<Chunk>> loads = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                if (!world.isChunkGenerated(chunkX, chunkZ)) {
                    loads.add(CompletableFuture.completedFuture(null));
                    continue;
                }
                loads.add(world.getChunkAtAsync(chunkX, chunkZ, false));
            }
        }
        CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (error != null) {
                        result.complete("Snapshot chunk load failed: " + error.getMessage());
                        return;
                    }
                    Map<Long, ChunkSnapshot> snapshots = new ConcurrentHashMap<>();
                    List<Chunk> held = new ArrayList<>();
                    try {
                        for (CompletableFuture<Chunk> load : loads) {
                            Chunk chunk = load.getNow(null);
                            if (chunk == null) {
                                continue;
                            }
                            if (world.addPluginChunkTicket(chunk.getX(), chunk.getZ(), plugin)) {
                                held.add(chunk);
                            }
                            snapshots.put(SnapshotVoxelWorld.chunkKey(chunk.getX(), chunk.getZ()),
                                    chunk.getChunkSnapshot(false, false, false, true));
                        }
                        SnapshotVoxelWorld view = new SnapshotVoxelWorld(snapshots, world.getMinHeight(), world.getMaxHeight());
                        renderer.execute(() -> renderAndWrite(pose, view, result));
                    } finally {
                        for (Chunk chunk : held) {
                            world.removePluginChunkTicket(chunk.getX(), chunk.getZ(), plugin);
                        }
                    }
                }));
        return result;
    }

    private void renderAndWrite(Location pose, SnapshotVoxelWorld view, CompletableFuture<String> result) {
        try {
            SoftwareRaycaster raycaster = new SoftwareRaycaster(
                    view,
                    textures,
                    settings.cameraMaxDistance(),
                    settings.cameraFogStart(),
                    settings.cameraFov()
            );
            BufferedImage image = raycaster.render(
                    pose.getX(),
                    pose.getY(),
                    pose.getZ(),
                    pose.getYaw(),
                    pose.getPitch(),
                    settings.cameraWidth(),
                    settings.cameraHeight()
            );
            String map = settings.blueMapMap().isBlank() ? pose.getWorld().getName() : settings.blueMapMap();
            String blueMap = BlueMapUrl.url(
                    settings.blueMapBaseUrl(),
                    map,
                    pose.getX(),
                    pose.getY(),
                    pose.getZ(),
                    pose.getYaw(),
                    pose.getPitch()
            );
            Path folder = plugin.getDataFolder().toPath().resolve(settings.snapshotFolder());
            SnapshotFiles.Written written = SnapshotFiles.write(
                    folder,
                    image,
                    pose.getWorld().getName(),
                    pose.getX(),
                    pose.getY(),
                    pose.getZ(),
                    pose.getYaw(),
                    pose.getPitch(),
                    blueMap,
                    textures.available()
            );
            SnapshotFiles.cleanup(folder, settings.snapshotKeepCount(), settings.snapshotKeepHours());
            String message = String.format(Locale.ROOT,
                    "snapshot %s world=%s x=%.2f y=%.2f z=%.2f yaw=%.2f pitch=%.2f textured=%s bluemap=%s",
                    written.png().toAbsolutePath(),
                    pose.getWorld().getName(),
                    pose.getX(),
                    pose.getY(),
                    pose.getZ(),
                    pose.getYaw(),
                    pose.getPitch(),
                    textures.available(),
                    blueMap);
            result.complete(message);
        } catch (Exception ex) {
            plugin.getLogger().warning("Snapshot render failed: " + ex.getMessage());
            result.complete("Snapshot render failed: " + ex.getMessage());
        }
    }

    public Path snapshotFolder() {
        return plugin.getDataFolder().toPath().resolve(settings.snapshotFolder());
    }

    public void close() {
        renderer.shutdownNow();
        textures.close();
    }

    private TextureAtlas openTextures() {
        if (!settings.texturesEnabled()) {
            return TextureAtlas.empty();
        }
        Path configured = settings.vanillaJar().isBlank() ? null : Path.of(settings.vanillaJar());
        Path serverRoot = plugin.getServer().getWorldContainer().toPath();
        TextureAtlas atlas = TextureAtlas.open(configured, serverRoot, plugin.getLogger());
        if (settings.texturesRequired() && !atlas.available()) {
            plugin.getLogger().warning("camera.textures is on, but no vanilla block textures were found.");
        }
        return atlas;
    }
}
