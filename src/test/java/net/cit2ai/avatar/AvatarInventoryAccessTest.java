package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarInventoryAccessTest {
    @Test
    void giveScopeAndTakeDefaultsMatchCompanionRules() {
        assertTrue(AvatarInventoryAccess.canGive(
                AvatarInventoryAccess.GiveScope.ANYONE, false, true, false, "Steve", List.of()));
        assertFalse(AvatarInventoryAccess.canGive(
                AvatarInventoryAccess.GiveScope.COMPANION, false, true, false, "Steve", List.of()));
        assertTrue(AvatarInventoryAccess.canGive(
                AvatarInventoryAccess.GiveScope.LIST, false, true, false, "Steve", List.of("steve")));
        assertTrue(AvatarInventoryAccess.canTake(true, false, false));
        assertFalse(AvatarInventoryAccess.canTake(false, false, false));
        assertTrue(AvatarInventoryAccess.canTake(false, true, false));
    }
}
