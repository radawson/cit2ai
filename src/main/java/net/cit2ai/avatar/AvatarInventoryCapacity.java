package net.cit2ai.avatar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bukkit-free 36-slot capacity checks. Runtime give/take uses the same merge
 * rules against live ItemStacks.
 */
public final class AvatarInventoryCapacity {
    public static final int STORAGE_SLOTS = 36;

    private AvatarInventoryCapacity() {
    }

    public record Slot(String key, int amount, int maxStack) {
        public Slot {
            key = key == null ? "" : key;
            amount = Math.max(0, amount);
            maxStack = Math.max(1, maxStack);
        }

        public boolean empty() {
            return key.isBlank() || amount <= 0;
        }

        public int space() {
            return empty() ? maxStack : Math.max(0, maxStack - amount);
        }
    }

    public static List<Slot> emptyStorage() {
        List<Slot> slots = new ArrayList<>(STORAGE_SLOTS);
        for (int i = 0; i < STORAGE_SLOTS; i++) {
            slots.add(new Slot("", 0, 64));
        }
        return slots;
    }

    public static int freeSpace(List<Slot> slots, Slot incoming) {
        if (incoming == null || incoming.empty()) {
            return 0;
        }
        int space = 0;
        for (Slot slot : normalize(slots)) {
            if (slot.empty()) {
                space += incoming.maxStack();
            } else if (slot.key().equals(incoming.key())) {
                space += slot.space();
            }
        }
        return space;
    }

    public static boolean canAccept(List<Slot> slots, Slot incoming) {
        return incoming != null && !incoming.empty() && freeSpace(slots, incoming) >= incoming.amount();
    }

    public static List<Slot> add(List<Slot> slots, Slot incoming) {
        if (!canAccept(slots, incoming)) {
            throw new IllegalStateException("inventory cannot accept item");
        }
        List<Slot> next = new ArrayList<>(normalize(slots));
        int remaining = incoming.amount();
        for (int i = 0; i < next.size() && remaining > 0; i++) {
            Slot slot = next.get(i);
            if (!slot.empty() && slot.key().equals(incoming.key()) && slot.space() > 0) {
                int moved = Math.min(slot.space(), remaining);
                next.set(i, new Slot(slot.key(), slot.amount() + moved, slot.maxStack()));
                remaining -= moved;
            }
        }
        for (int i = 0; i < next.size() && remaining > 0; i++) {
            Slot slot = next.get(i);
            if (slot.empty()) {
                int moved = Math.min(incoming.maxStack(), remaining);
                next.set(i, new Slot(incoming.key(), moved, incoming.maxStack()));
                remaining -= moved;
            }
        }
        return next;
    }

    public static int usedSlots(List<Slot> slots) {
        int used = 0;
        for (Slot slot : normalize(slots)) {
            if (!slot.empty()) {
                used++;
            }
        }
        return used;
    }

    private static List<Slot> normalize(List<Slot> slots) {
        List<Slot> next = emptyStorage();
        if (slots == null) {
            return next;
        }
        for (int i = 0; i < Math.min(STORAGE_SLOTS, slots.size()); i++) {
            next.set(i, Objects.requireNonNullElse(slots.get(i), new Slot("", 0, 64)));
        }
        return next;
    }
}
