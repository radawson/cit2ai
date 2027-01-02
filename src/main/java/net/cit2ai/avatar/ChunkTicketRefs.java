package net.cit2ai.avatar;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Reference counts for plugin chunk tickets shared by the avatar and companions.
 */
public final class ChunkTicketRefs {
    private final Map<Key, Integer> refs = new HashMap<>();

    public synchronized int acquire(String world, int x, int z) {
        Key key = new Key(world, x, z);
        int next = refs.getOrDefault(key, 0) + 1;
        refs.put(key, next);
        return next;
    }

    public synchronized int release(String world, int x, int z) {
        Key key = new Key(world, x, z);
        Integer current = refs.get(key);
        if (current == null) {
            return 0;
        }
        if (current <= 1) {
            refs.remove(key);
            return 0;
        }
        int next = current - 1;
        refs.put(key, next);
        return next;
    }

    public synchronized int count(String world, int x, int z) {
        return refs.getOrDefault(new Key(world, x, z), 0);
    }

    public synchronized void clear() {
        refs.clear();
    }

    public record Key(String world, int x, int z) {
        public Key {
            Objects.requireNonNull(world);
        }
    }
}
