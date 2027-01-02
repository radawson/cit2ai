package net.cit2ai.avatar;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Objects;
import java.util.Set;

public final class AvatarChunkTickets {
    private final PluginChunkTickets board;
    private final Set<Ticket> held = new HashSet<>();
    private final Set<Ticket> pinned = new HashSet<>();

    public AvatarChunkTickets(Plugin plugin) {
        this(new PluginChunkTickets(plugin));
    }

    public AvatarChunkTickets(PluginChunkTickets board) {
        this.board = board;
    }

    public void update(World world, int blockX, int blockZ, int radius) {
        if (world == null) {
            releaseOwned();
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
                board.release(ticket.world(), ticket.x(), ticket.z());
                iterator.remove();
            }
        }
        for (Ticket ticket : wanted) {
            if (held.add(ticket)) {
                World ticketWorld = world.getName().equals(ticket.world()) ? world : Bukkit.getWorld(ticket.world());
                board.acquire(ticketWorld, ticket.x(), ticket.z());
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
            board.acquire(world, chunkX, chunkZ);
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
    }

    public void releaseOwned() {
        for (Ticket ticket : held) {
            board.release(ticket.world(), ticket.x(), ticket.z());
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
