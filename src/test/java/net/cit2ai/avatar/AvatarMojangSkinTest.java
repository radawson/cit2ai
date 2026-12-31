package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarMojangSkinTest {
    @Test
    void parsesLookupAndSignedSessionProfile() {
        AvatarMojangSkin.Profile lookup = AvatarMojangSkin.parseLookup(
                "{\"id\":\"853c80ef3c3749fdaa49938b674adae6\",\"name\":\"HammerHedd\"}"
        ).orElseThrow();
        assertEquals("HammerHedd", lookup.name());
        assertEquals("853c80ef3c3749fdaa49938b674adae6", lookup.uuid());

        AvatarMojangSkin.Profile session = AvatarMojangSkin.parseSession("""
                {"id":"853c80ef3c3749fdaa49938b674adae6","name":"HammerHedd","properties":[
                  {"name":"textures","value":"dGV4dHVyZXM=","signature":"c2ln"}
                ]}
                """).orElseThrow();
        assertTrue(session.complete());
        assertEquals("dGV4dHVyZXM=", session.texture());
        assertEquals("c2ln", session.signature());
    }

    @Test
    void unsignedSessionWithoutSignatureIsRejected() {
        assertTrue(AvatarMojangSkin.parseSession("""
                {"id":"853c80ef3c3749fdaa49938b674adae6","name":"HammerHedd","properties":[
                  {"name":"textures","value":"dGV4dHVyZXM="}
                ]}
                """).isEmpty());
    }

    @Test
    void fetchSuccessCachesTextureAndOutageKeepsCache() {
        AvatarSkin requested = AvatarSkin.player("HammerHedd");
        AvatarMojangSkin.Profile fetched = new AvatarMojangSkin.Profile("HammerHedd", "abc", "fresh", "sig");
        AvatarSkin resolved = AvatarMojangSkin.resolve(requested, AvatarSkin.defaults(), fetched);
        assertEquals("fresh", resolved.texture());
        assertEquals("sig", resolved.signature());

        AvatarSkin cached = AvatarSkin.player("HammerHedd", "cached", "cached-sig");
        AvatarSkin fallback = AvatarMojangSkin.resolve(requested, cached, null);
        assertEquals("cached", fallback.texture());
        assertEquals("cached-sig", fallback.signature());
        assertFalse(AvatarMojangSkin.usesLivePlayerSkin());
    }
}
