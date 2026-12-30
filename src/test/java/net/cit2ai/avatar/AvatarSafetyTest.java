package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvatarSafetyTest {
    @Test
    void consoleCanAlwaysControl() {
        assertTrue(AvatarSafety.canControl(true, false, false));
    }

    @Test
    void playersNeedOpAndPermission() {
        assertFalse(AvatarSafety.canControl(false, false, true));
        assertFalse(AvatarSafety.canControl(false, true, false));
        assertTrue(AvatarSafety.canControl(false, true, true));
    }

    @Test
    void townChatAndTownNpcsCannotCommandAvatar() {
        assertFalse(AvatarSafety.chatMayCommandAvatar());
        assertFalse(AvatarSafety.townNpcMayCommandAvatar());
    }

    @Test
    void restMustStayOnLoopbackWithARealToken() {
        assertTrue(AvatarSafety.restBindAllowed("127.0.0.1"));
        assertTrue(AvatarSafety.restBindAllowed("localhost"));
        assertFalse(AvatarSafety.restBindAllowed("0.0.0.0"));
        assertFalse(AvatarSafety.restBindAllowed("10.10.15.145"));
        assertFalse(AvatarSafety.restTokenPresent("short"));
        assertTrue(AvatarSafety.restTokenPresent("0123456789abcdef"));
    }

    @Test
    void mutatingActionsAreNamed() {
        assertTrue(AvatarSafety.isMutatingAction("walk"));
        assertTrue(AvatarSafety.isMutatingAction("SNAP"));
        assertFalse(AvatarSafety.isMutatingAction("where"));
    }
}
