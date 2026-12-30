package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocationParserTest {
    @Test
    void parsesWorldAndCoordinates() {
        LocationParser.Target target = LocationParser.parse("world", new String[]{"walk", "nether", "1", "70", "2"}, 1).orElseThrow();
        assertEquals("nether", target.world());
        assertEquals(1.0, target.x());
        assertEquals(70.0, target.y());
        assertEquals(2.0, target.z());
    }

    @Test
    void parsesYawPitchLook() {
        LocationParser.Target target = LocationParser.parse("world", new String[]{"look", "90", "-15"}, 1).orElseThrow();
        assertTrue(target.hasLook());
        assertEquals(90f, target.yaw());
        assertEquals(-15f, target.pitch());
    }
}
