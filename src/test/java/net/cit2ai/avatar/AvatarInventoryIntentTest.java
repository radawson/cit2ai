package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarInventoryIntentTest {
    @Test
    void parsesTheRequestedChatExamples() {
        AvatarInventoryIntent.Intent wear = AvatarInventoryIntent.parse("wear this helmet");
        assertEquals(AvatarInventoryIntent.Action.EQUIP, wear.action());
        assertEquals("helmet", wear.item());
        assertEquals(AvatarEquipSlots.HEAD, wear.slot());
        assertTrue(wear.heldItem());

        AvatarInventoryIntent.Intent hold = AvatarInventoryIntent.parse("hold the sword");
        assertEquals(AvatarInventoryIntent.Action.EQUIP, hold.action());
        assertEquals("sword", hold.item());
        assertEquals(AvatarEquipSlots.HAND, hold.slot());

        AvatarInventoryIntent.Intent carrying = AvatarInventoryIntent.parse("what are you carrying?");
        assertEquals(AvatarInventoryIntent.Action.INVENTORY, carrying.action());

        AvatarInventoryIntent.Intent back = AvatarInventoryIntent.parse("give me back the bread");
        assertEquals(AvatarInventoryIntent.Action.TAKE, back.action());
        assertEquals("bread", back.item());
    }

    @Test
    void rejectsUnsafeOrUnknownModelActions() {
        assertFalse(AvatarInventoryIntent.parse("/give Steve diamond").matched());
        assertTrue(AvatarInventoryIntent.parseModel("{\"action\":\"equip\",\"item\":\"helmet\",\"slot\":\"head\"}").isPresent());
        assertTrue(AvatarInventoryIntent.parseModel("{\"action\":\"op\",\"item\":\"steve\"}").isEmpty());
        assertTrue(AvatarInventoryIntent.parseModel("{\"action\":\"equip\",\"item\":\"helmet\",\"slot\":\"/op\"}").isEmpty());
        assertEquals(
                AvatarInventoryIntent.Action.NONE,
                AvatarInventoryIntent.parseModel("{\"action\":\"none\"}").orElseThrow().action()
        );
    }
}
