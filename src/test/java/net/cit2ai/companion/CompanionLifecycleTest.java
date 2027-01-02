package net.cit2ai.companion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionLifecycleTest {
    @Test
    void logoutDespawnsByDefaultAndParkKeepsTheNpc() {
        assertEquals(
                CompanionLifecycle.LogoutAction.DESPAWN,
                CompanionLifecycle.onLogout(true, CompanionSettings.LogoutBehavior.DESPAWN)
        );
        assertEquals(
                CompanionLifecycle.LogoutAction.PARK,
                CompanionLifecycle.onLogout(true, CompanionSettings.LogoutBehavior.PARK)
        );
        assertEquals(
                CompanionLifecycle.LogoutAction.NONE,
                CompanionLifecycle.onLogout(false, CompanionSettings.LogoutBehavior.DESPAWN)
        );
    }

    @Test
    void loginRespawnsDespawnedCompanionsAndResumesParkedOnes() {
        assertEquals(CompanionLifecycle.LoginAction.RESPAWN, CompanionLifecycle.onLogin(true, false, false));
        assertEquals(CompanionLifecycle.LoginAction.RESUME, CompanionLifecycle.onLogin(true, true, true));
        assertEquals(CompanionLifecycle.LoginAction.NONE, CompanionLifecycle.onLogin(false, false, false));
    }

    @Test
    void maxPerPlayerBlocksASecondSummon() {
        assertTrue(CompanionLifecycle.canSummon(0, 1));
        assertFalse(CompanionLifecycle.canSummon(1, 1));
        assertTrue(CompanionLifecycle.canSummon(1, 2));
    }
}
