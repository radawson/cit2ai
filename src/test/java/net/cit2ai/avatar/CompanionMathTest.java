package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionMathTest {
    @Test
    void standBehindUsesPlayerYaw() {
        CompanionMath.Point player = new CompanionMath.Point(0, 64, 0);
        CompanionMath.Point south = CompanionMath.standBehind(player, 0, 3);
        assertEquals(0.0, south.x(), 1.0e-6);
        assertEquals(-3.0, south.z(), 1.0e-6);

        CompanionMath.Point west = CompanionMath.standBehind(player, 90, 3);
        assertEquals(3.0, west.x(), 1.0e-6);
        assertEquals(0.0, west.z(), 1.0e-6);
    }

    @Test
    void catchUpWhenFarOrCrossWorld() {
        assertTrue(CompanionMath.shouldCatchUp(20, true, 18));
        assertTrue(CompanionMath.shouldCatchUp(2, false, 18));
        assertFalse(CompanionMath.shouldCatchUp(4, true, 18));
    }

    @Test
    void plainFollowCatchUpWhenTargetIsFar() {
        double catchUp = CompanionMath.followCatchUpDistance(18.0, 18.0);
        assertEquals(
                CompanionMath.FollowStance.CATCH_UP,
                CompanionMath.followStance(55.0, true, 3.0, catchUp, CompanionMath.FollowStance.APPROACH)
        );
        assertEquals(
                CompanionMath.FollowStance.APPROACH,
                CompanionMath.followStance(12.0, true, 3.0, catchUp, null)
        );
        assertEquals(18.0, CompanionMath.followCatchUpDistance(0.0, 18.0), 1.0e-9);
        assertEquals(24.0, CompanionMath.followCatchUpDistance(24.0, 18.0), 1.0e-9);
    }

    @Test
    void omittedFollowCatchUpUsesCompanionSetting() {
        org.bukkit.configuration.file.YamlConfiguration config = new org.bukkit.configuration.file.YamlConfiguration();
        config.set("avatar.companion.catch-up-distance", 30.0);
        org.bukkit.configuration.file.YamlConfiguration defaults = new org.bukkit.configuration.file.YamlConfiguration();
        defaults.set("avatar.follow.catch-up-distance", 18.0);
        config.setDefaults(defaults);
        AvatarCompanionSettings settings = AvatarCompanionSettings.from(config);
        assertEquals(30.0, settings.catchUpDistance(), 1.0e-9);
        assertEquals(30.0, settings.followCatchUpDistance(), 1.0e-9);

        config.set("avatar.follow.catch-up-distance", 24.0);
        AvatarCompanionSettings overridden = AvatarCompanionSettings.from(config);
        assertEquals(24.0, overridden.followCatchUpDistance(), 1.0e-9);
    }

    @Test
    void holdBandKeepsSpacingWithoutChasing() {
        assertEquals(3.0, CompanionMath.holdInner(3.0), 1.0e-9);
        assertEquals(5.0, CompanionMath.holdOuter(3.0), 1.0e-9);
        assertEquals(CompanionMath.FollowStance.HOLD, stance(3.0, null));
        assertEquals(CompanionMath.FollowStance.HOLD, stance(4.2, null));
        assertEquals(CompanionMath.FollowStance.HOLD, stance(5.0, null));
        assertEquals(CompanionMath.FollowStance.APPROACH, stance(5.1, null));
        assertEquals(CompanionMath.FollowStance.STEP_BACK, stance(2.0, null));
        assertEquals(CompanionMath.FollowStance.CATCH_UP, stance(18.0, null));
        assertEquals(
                CompanionMath.FollowStance.CATCH_UP,
                CompanionMath.followStance(4.0, false, 3.0, 18.0, CompanionMath.FollowStance.HOLD)
        );
    }

    @Test
    void hysteresisPreventsHoldOscillation() {
        CompanionMath.FollowStance hold = CompanionMath.FollowStance.HOLD;
        assertEquals(CompanionMath.FollowStance.HOLD, stance(2.4, hold));
        assertEquals(CompanionMath.FollowStance.STEP_BACK, stance(2.2, hold));
        assertEquals(CompanionMath.FollowStance.HOLD, stance(5.6, hold));
        assertEquals(CompanionMath.FollowStance.APPROACH, stance(5.8, hold));

        CompanionMath.FollowStance stepping = CompanionMath.FollowStance.STEP_BACK;
        assertEquals(CompanionMath.FollowStance.STEP_BACK, stance(2.6, stepping));
        assertEquals(CompanionMath.FollowStance.HOLD, stance(3.0, stepping));

        CompanionMath.FollowStance approaching = CompanionMath.FollowStance.APPROACH;
        assertEquals(CompanionMath.FollowStance.APPROACH, stance(5.4, approaching));
        assertEquals(CompanionMath.FollowStance.HOLD, stance(5.0, approaching));
        assertEquals(CompanionMath.FollowStance.STEP_BACK, stance(2.5, approaching));
    }

    @Test
    void retargetOnlyAfterMeaningfulStandMove() {
        CompanionMath.Point first = new CompanionMath.Point(0, 64, 0);
        CompanionMath.Point nearby = new CompanionMath.Point(0.4, 64, 0.3);
        CompanionMath.Point far = new CompanionMath.Point(1.2, 64, 0);
        assertTrue(CompanionMath.targetMoved(null, first));
        assertFalse(CompanionMath.targetMoved(first, nearby));
        assertTrue(CompanionMath.targetMoved(first, far));
    }

    @Test
    void followMarginNeverUsesZero() {
        assertEquals(3.0, CompanionMath.followMargin(3.0), 1.0e-9);
        assertEquals(3.0, CompanionMath.followMargin(0.0), 1.0e-9);
        assertTrue(CompanionMath.followMargin(-4.0) > 0.0);
        assertTrue(CompanionMath.tooClose(2.9, 3.0));
        assertFalse(CompanionMath.tooClose(3.0, 3.0));
    }

    private static CompanionMath.FollowStance stance(double distance, CompanionMath.FollowStance previous) {
        return CompanionMath.followStance(distance, true, 3.0, 18.0, previous);
    }

    @Test
    void doorwayStepAsideMovesOffThePlayerTile() {
        CompanionMath.Point player = new CompanionMath.Point(10, 64, 10);
        CompanionMath.Point aside = CompanionMath.stepAside(player, 0, 1.6);
        assertTrue(aside.distance(player) > 1.5);
    }

    @Test
    void abilitiesStayGatedByConfigAndPermission() {
        AvatarAbilities abilities = new AvatarAbilities(new AvatarCompanionSettings(3, 18, 40, 16, 32, 20, false, false));
        assertFalse(abilities.fightAllowed(true));
        assertFalse(abilities.carryAllowed(true));
        AvatarAbilities enabled = new AvatarAbilities(new AvatarCompanionSettings(3, 18, 40, 16, 32, 20, true, true));
        assertFalse(enabled.fightAllowed(false));
        assertTrue(enabled.fightAllowed(true));
    }

    @Test
    void eventBusReturnsOnlyNewerEvents() {
        AvatarEventBus bus = new AvatarEventBus(16);
        bus.publish("player_chat", java.util.Map.of("message", "hello"));
        AvatarEvent second = bus.publish("companion_location", java.util.Map.of("world", "world"));
        assertEquals(1, bus.after(1).size());
        assertEquals(second.id(), bus.after(1).getFirst().id());
    }
}
