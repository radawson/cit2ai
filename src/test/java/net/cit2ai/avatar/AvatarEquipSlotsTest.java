package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarEquipSlotsTest {
    @Test
    void armorAndShieldPickTheMatchingSlot() {
        assertEquals(AvatarEquipSlots.HEAD, AvatarEquipSlots.autoSlot("DIAMOND_HELMET"));
        assertEquals(AvatarEquipSlots.HEAD, AvatarEquipSlots.autoSlot("TURTLE_HELMET"));
        assertEquals(AvatarEquipSlots.HEAD, AvatarEquipSlots.autoSlot("CARVED_PUMPKIN"));
        assertEquals(AvatarEquipSlots.CHEST, AvatarEquipSlots.autoSlot("IRON_CHESTPLATE"));
        assertEquals(AvatarEquipSlots.CHEST, AvatarEquipSlots.autoSlot("ELYTRA"));
        assertEquals(AvatarEquipSlots.LEGS, AvatarEquipSlots.autoSlot("GOLDEN_LEGGINGS"));
        assertEquals(AvatarEquipSlots.FEET, AvatarEquipSlots.autoSlot("LEATHER_BOOTS"));
        assertEquals(AvatarEquipSlots.OFFHAND, AvatarEquipSlots.autoSlot("SHIELD"));
        assertEquals(AvatarEquipSlots.HAND, AvatarEquipSlots.autoSlot("DIAMOND_SWORD"));
        assertEquals(AvatarEquipSlots.HAND, AvatarEquipSlots.autoSlot("BREAD"));
    }

    @Test
    void slotAliasesParse() {
        assertEquals(AvatarEquipSlots.HEAD, AvatarEquipSlots.parse("helmet").orElseThrow());
        assertEquals(AvatarEquipSlots.OFFHAND, AvatarEquipSlots.parse("off-hand").orElseThrow());
        assertEquals("HELMET", AvatarEquipSlots.citizensSlot("head"));
        assertEquals("OFF_HAND", AvatarEquipSlots.citizensSlot("offhand"));
        assertTrue(AvatarEquipSlots.parse("pocket").isEmpty());
    }

    @Test
    void equipArgsKeepMultiWordNames() {
        AvatarEquipSlots.EquipArgs sword = AvatarEquipSlots.parseEquipArgs("diamond sword");
        assertEquals("diamond sword", sword.query());
        assertEquals("", sword.slot());

        AvatarEquipSlots.EquipArgs held = AvatarEquipSlots.parseEquipArgs("diamond sword hand");
        assertEquals("diamond sword", held.query());
        assertEquals(AvatarEquipSlots.HAND, held.slot());

        AvatarEquipSlots.EquipArgs slot = AvatarEquipSlots.parseEquipArgs("3 head");
        assertEquals("3", slot.query());
        assertEquals(AvatarEquipSlots.HEAD, slot.slot());
    }
}
