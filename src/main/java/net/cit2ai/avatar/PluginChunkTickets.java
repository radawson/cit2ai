package net.cit2ai.avatar;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * One Bukkit plugin chunk ticket per chunk, held while any avatar or companion still needs it.
 */
public final class PluginChunkTickets {
    private final Plugin plugin;
    private final ChunkTicketRefs refs = new ChunkTicketRefs();

    public PluginChunkTickets(Plugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void acquire(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return;
        }
        if (refs.acquire(world.getName(), chunkX, chunkZ) == 1) {
            world.addPluginChunkTicket(chunkX, chunkZ, plugin);
        }
    }

    public synchronized void release(String worldName, int chunkX, int chunkZ) {
        if (worldName == null) {
            return;
        }
        if (refs.release(worldName, chunkX, chunkZ) == 0) {
            World world = Bukkit.getWorld(worldName);
            if (world != null) {
                world.removePluginChunkTicket(chunkX, chunkZ, plugin);
            }
        }
    }

    public synchronized void releaseAll() {
        refs.clear();
        plugin.getServer().getWorlds().forEach(world -> world.removePluginChunkTickets(plugin));
    }
}
