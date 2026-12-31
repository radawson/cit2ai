package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarSkinTest {
    @Test
    void blankAndNoneKeepFixedDefaultIndependentOfName() {
        assertTrue(AvatarSkin.parse(null).isDefault());
        assertTrue(AvatarSkin.parse("").isDefault());
        assertTrue(AvatarSkin.parse("none").isDefault());
        assertTrue(AvatarSkin.parse("  NONE  ").isDefault());
        assertEquals("none", AvatarSkin.defaults().persistKind());
    }

    @Test
    void playerNameAndTextureMapAreParsed() {
        AvatarSkin player = AvatarSkin.parse("HammerHedd");
        assertEquals(AvatarSkin.Kind.PLAYER, player.kind());
        assertEquals("HammerHedd", player.playerName());
        assertFalse(player.hasCachedTexture());

        AvatarSkin texture = AvatarSkin.parse(Map.of(
                "texture", "abc",
                "signature", "sig"
        ));
        assertEquals(AvatarSkin.Kind.TEXTURE, texture.kind());
        assertEquals("abc", texture.texture());
        assertEquals("sig", texture.signature());
    }

    @Test
    void persistedPlayerSkinKeepsCachedTexture() {
        AvatarSkin cached = AvatarSkin.fromPersisted("player", "HammerHedd", "value", "signature");
        assertEquals(AvatarSkin.Kind.PLAYER, cached.kind());
        assertTrue(cached.hasCachedTexture());
        assertEquals("value", cached.texture());
        assertEquals("signature", cached.signature());
    }
}
