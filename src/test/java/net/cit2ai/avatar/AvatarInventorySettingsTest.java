package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarInventorySettingsTest {
    @Test
    void sneakGivesTheStackOnlyWhenTheSettingIsOn() {
        AvatarInventorySettings enabled = new AvatarInventorySettings(
                true, true, 8.0, AvatarInventoryAccess.GiveScope.ANYONE, List.of(), true, true
        );
        assertFalse(enabled.giveWholeStack(false));
        assertTrue(enabled.giveWholeStack(true));

        AvatarInventorySettings disabled = new AvatarInventorySettings(
                true, false, 8.0, AvatarInventoryAccess.GiveScope.ANYONE, List.of(), true, true
        );
        assertFalse(disabled.giveWholeStack(false));
        assertFalse(disabled.giveWholeStack(true));
    }
}
