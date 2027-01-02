package net.cit2ai.avatar;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;

public final class AvatarChunkTickets {
    private final Plugin plugin;
    private final Set<Ticket> held = new HashSet<>();
    private final Set<Ticket> pinned = new HashSet<>();

    public AvatarChunkTickets(Plugin plugin) {
        this.plugin = plugin;
    }

    public void update(World world, int blockX, int blockZ, int radius) {
        if (world == null) {
            releaseAll();
            return;
        }
        int centerX = blockX >> 4;
        int centerZ = blockZ >> 4;
        Set<Ticket> wanted = new HashSet<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                wanted.add(new Ticket(world.getName(), centerX + dx, centerZ + dz));
            }
        }
        Iterator<Ticket> iterator = held.iterator();
        while (iterator.hasNext()) {
            Ticket ticket = iterator.next();
            if (!wanted.contains(ticket) && !pinned.contains(ticket)) {
                World ticketWorld = Bukkit.getWorld(ticket.world());
                if (ticketWorld != null) {
                    ticketWorld.removePluginChunkTicket(ticket.x(), ticket.z(), plugin);
                }
                iterator.remove();
            }
        }
        for (Ticket ticket : wanted) {
            if (held.add(ticket)) {
                world.addPluginChunkTicket(ticket.x(), ticket.z(), plugin);
            }
        }
    }

    public void pinChunk(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return;
        }
        Ticket ticket = new Ticket(world.getName(), chunkX, chunkZ);
        pinned.add(ticket);
        if (held.add(ticket)) {
            world.addPluginChunkTicket(chunkX, chunkZ, plugin);
        }
    }

    public void unpinChunk(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return;
        }
        pinned.remove(new Ticket(world.getName(), chunkX, chunkZ));
    }

    public void releaseAll() {
        releaseOwned();
        plugin.getServer().getWorlds().forEach(world -> world.removePluginChunkTickets(plugin));
    }

    public void releaseOwned() {
        for (Ticket ticket : held) {
            World world = Bukkit.getWorld(ticket.world());
            if (world != null) {
                world.removePluginChunkTicket(ticket.x(), ticket.z(), plugin);
            }
        }
        held.clear();
        pinned.clear();
    }

    public int heldCount() {
        return held.size();
    }

    private record Ticket(String world, int x, int z) {
        private Ticket {
            Objects.requireNonNull(world);
        }
    }
}
