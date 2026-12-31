package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarPresenceTest {
    @Test
    void restoreKeepsSavedNameLocationSkinAndCompanion() {
        UUID npc = UUID.randomUUID();
        UUID companion = UUID.randomUUID();
        AvatarState saved = new AvatarState(
                npc, 3, "Minecraft", "world", 12.5, 70.0, -4.0, 90f, -5f, false, true, 10L,
                true, companion, "Rick", AvatarSkin.player("HammerHedd", "tex", "sig")
        );
        AvatarPresence.Plan plan = AvatarPresence.restore(saved, true, true, "Guide");
        assertTrue(plan.restore());
        assertEquals(npc, plan.npcId());
        assertEquals("Minecraft", plan.name());
        assertEquals("world", plan.world());
        assertEquals(12.5, plan.x());
        assertEquals(70.0, plan.y());
        assertEquals(-4.0, plan.z());
        assertEquals(AvatarSkin.Kind.PLAYER, plan.skin().kind());
        assertEquals("HammerHedd", plan.skin().playerName());
        assertEquals("tex", plan.skin().texture());
        assertTrue(plan.companion());
        assertEquals(companion, plan.companionId());
        assertEquals("Rick", plan.companionName());
        assertEquals(AvatarPresence.CompanionMode.WAITING, plan.companionMode(false));
        assertEquals(AvatarPresence.CompanionMode.FOLLOWING, plan.companionMode(true));
    }

    @Test
    void restoreSkipsDespawnedOrDisabledState() {
        AvatarState saved = new AvatarState(
                UUID.randomUUID(), 1, "Guide", "world", 0, 64, 0, 0, 0, false, false, 1L
        );
        assertFalse(AvatarPresence.restore(saved, true, true, "Guide").restore());
        AvatarState spawned = new AvatarState(
                UUID.randomUUID(), 1, "Guide", "world", 0, 64, 0, 0, 0, false, true, 1L
        );
        assertFalse(AvatarPresence.restore(spawned, false, true, "Guide").restore());
        assertFalse(AvatarPresence.restore(spawned, true, false, "Guide").restore());
    }

    @Test
    void reloadAppliesConfigNameAndSkinButKeepsLivePoseAndCompanion() {
        UUID companion = UUID.randomUUID();
        AvatarState saved = new AvatarState(
                UUID.randomUUID(), 2, "Guide", "world", 1, 64, 1, 0f, 0f, false, true, 2L,
                true, companion, "Rick", AvatarSkin.defaults()
        );
        AvatarPresence.Plan plan = AvatarPresence.reload(
                saved,
                "world_nether",
                8.0,
                72.0,
                9.0,
                45f,
                10f,
                false,
                true,
                companion,
                "Rick",
                "Minecraft",
                AvatarSkin.player("HammerHedd")
        );
        assertTrue(plan.restore());
        assertEquals("Minecraft", plan.name());
        assertEquals("world_nether", plan.world());
        assertEquals(8.0, plan.x());
        assertEquals(72.0, plan.y());
        assertEquals(9.0, plan.z());
        assertEquals("HammerHedd", plan.skin().playerName());
        assertEquals(companion, plan.companionId());
        assertTrue(plan.companion());
        assertEquals(saved.npcId(), plan.npcId());
    }

    @Test
    void reloadDoesNotRespawnDespawnedAvatarFromStoredPose() {
        AvatarState saved = new AvatarState(
                UUID.randomUUID(), 2, "Guide", "world", 1, 64, 1, 0f, 0f, false, false, 2L
        );
        AvatarPresence.Plan plan = AvatarPresence.reload(
                saved, null, null, null, null, null, null, false,
                false, null, "", "Minecraft", AvatarSkin.defaults()
        );
        assertFalse(plan.restore());
    }

    @Test
    void reloadKeepsLiveCompanionOffEvenIfSavedStateIsStale() {
        UUID companion = UUID.randomUUID();
        AvatarState saved = new AvatarState(
                UUID.randomUUID(), 2, "Guide", "world", 1, 64, 1, 0f, 0f, false, true, 2L,
                true, companion, "Rick", AvatarSkin.defaults()
        );
        AvatarPresence.Plan plan = AvatarPresence.reload(
                saved, "world", 1.0, 64.0, 1.0, 0f, 0f, false,
                false, null, "", "Guide", AvatarSkin.defaults()
        );
        assertTrue(plan.restore());
        assertFalse(plan.companion());
        assertEquals(null, plan.companionId());
    }

    @Test
    void companionQuitWaitsAndJoinResumes() {
        UUID target = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertEquals(AvatarPresence.CompanionMode.WAITING, AvatarPresence.afterQuit(true, target, target));
        assertEquals(AvatarPresence.CompanionMode.FOLLOWING, AvatarPresence.afterQuit(true, target, other));
        assertEquals(AvatarPresence.CompanionMode.FOLLOWING, AvatarPresence.afterJoin(true, target, target));
        assertEquals(AvatarPresence.CompanionMode.WAITING, AvatarPresence.afterJoin(true, target, other));
        assertTrue(AvatarPresence.idleInPlace(AvatarPresence.CompanionMode.WAITING));
        assertFalse(AvatarPresence.holdFollowTickets(AvatarPresence.CompanionMode.WAITING));
        assertTrue(AvatarPresence.holdFollowTickets(AvatarPresence.CompanionMode.FOLLOWING));
    }

    @Test
    void persistedIdleKeepsChunkTicketsWhenKeepLoaded() {
        assertTrue(AvatarPresence.meantToStaySpawned(true, true));
        assertTrue(AvatarPresence.holdChunkTickets(true, true, true, false));
        assertTrue(AvatarPresence.keepCitizensChunkLoaded(true, true));
    }

    @Test
    void explicitDespawnReleasesChunkTickets() {
        assertFalse(AvatarPresence.meantToStaySpawned(false, true));
        assertFalse(AvatarPresence.holdChunkTickets(false, true, true, false));
        assertFalse(AvatarPresence.shouldRespawn(false, true, true, false, true, false));
    }

    @Test
    void shouldBeSpawnedButIsNotRespawnsWhenKeepLoaded() {
        assertTrue(AvatarPresence.shouldRespawn(true, true, true, false, true, false));
        assertFalse(AvatarPresence.shouldRespawn(true, true, true, true, true, false));
        assertFalse(AvatarPresence.shouldRespawn(true, true, false, false, true, false));
    }

    @Test
    void keepLoadedFalseReleasesIdleTicketsAndRespawnsOnActivity() {
        assertFalse(AvatarPresence.holdChunkTickets(true, true, false, false));
        assertTrue(AvatarPresence.holdChunkTickets(true, true, false, true));
        assertFalse(AvatarPresence.keepCitizensChunkLoaded(true, false));
        assertFalse(AvatarPresence.shouldRespawn(true, true, true, false, false, false));
        assertTrue(AvatarPresence.shouldRespawn(true, true, true, false, false, true));
    }

    @Test
    void persistOffBehavesAsBefore() {
        assertFalse(AvatarPresence.meantToStaySpawned(true, false));
        assertFalse(AvatarPresence.holdChunkTickets(true, false, true, false));
        assertTrue(AvatarPresence.holdChunkTickets(true, false, true, true));
        assertFalse(AvatarPresence.keepCitizensChunkLoaded(false, true));
        assertFalse(AvatarPresence.shouldRespawn(true, false, true, false, true, false));
        assertFalse(AvatarPresence.shouldRespawn(true, false, true, false, true, true));
    }

    @Test
    void missingNpcDoesNotRespawn() {
        assertFalse(AvatarPresence.shouldRespawn(true, true, false, false, true, false));
        assertFalse(AvatarPresence.shouldRespawn(true, true, false, false, true, true));
    }
}
