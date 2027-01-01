package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarInventoryCapacityTest {
    @Test
    void emptyInventoryAcceptsAStackAndFullInventoryRefuses() {
        List<AvatarInventoryCapacity.Slot> empty = AvatarInventoryCapacity.emptyStorage();
        AvatarInventoryCapacity.Slot bread = new AvatarInventoryCapacity.Slot("bread", 3, 64);
        assertTrue(AvatarInventoryCapacity.canAccept(empty, bread));
        List<AvatarInventoryCapacity.Slot> filled = empty;
        for (int i = 0; i < AvatarInventoryCapacity.STORAGE_SLOTS; i++) {
            filled = AvatarInventoryCapacity.add(filled, new AvatarInventoryCapacity.Slot("stone-" + i, 64, 64));
        }
        assertEquals(36, AvatarInventoryCapacity.usedSlots(filled));
        assertFalse(AvatarInventoryCapacity.canAccept(filled, bread));
    }

    @Test
    void similarStacksMergeUntilMaxStack() {
        List<AvatarInventoryCapacity.Slot> slots = AvatarInventoryCapacity.add(
                AvatarInventoryCapacity.emptyStorage(),
                new AvatarInventoryCapacity.Slot("bread", 60, 64)
        );
        assertTrue(AvatarInventoryCapacity.canAccept(slots, new AvatarInventoryCapacity.Slot("bread", 4, 64)));
        List<AvatarInventoryCapacity.Slot> merged = AvatarInventoryCapacity.add(
                slots,
                new AvatarInventoryCapacity.Slot("bread", 4, 64)
        );
        assertEquals(1, AvatarInventoryCapacity.usedSlots(merged));
        assertEquals(64, merged.getFirst().amount());
    }
}
