package net.cit2ai.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueMapUrlTest {
    @Test
    void rotationIsYawPlusPiNormalized() {
        assertEquals(Math.PI, BlueMapUrl.rotationRadians(0), 1.0e-9);
        assertEquals(0.0, BlueMapUrl.rotationRadians(180), 1.0e-9);
        double wrapped = BlueMapUrl.rotationRadians(-90);
        assertTrue(wrapped >= 0 && wrapped < Math.PI * 2);
        assertEquals(Math.PI / 2.0, wrapped, 1.0e-9);
    }

    @Test
    void angleIsHalfPiMinusPitch() {
        assertEquals(Math.PI / 2.0, BlueMapUrl.angleRadians(0), 1.0e-9);
        assertEquals(0.0, BlueMapUrl.angleRadians(90), 1.0e-9);
        assertEquals(Math.PI, BlueMapUrl.angleRadians(-90), 1.0e-9);
    }

    @Test
    void hashUsesFreeFlightFieldOrder() {
        String hash = BlueMapUrl.hash("world", 10.5, 65.62, -4.0, 0, 0);
        String[] parts = hash.substring(1).split(":");
        assertEquals(10, parts.length);
        assertEquals("world", parts[0]);
        assertEquals("10.50", parts[1]);
        assertEquals("65.62", parts[2]);
        assertEquals("-4.00", parts[3]);
        assertEquals("0", parts[4]);
        assertEquals("3.1416", parts[5]);
        assertEquals("1.5708", parts[6]);
        assertEquals("0", parts[7]);
        assertEquals("0", parts[8]);
        assertEquals("free", parts[9]);
    }

    @Test
    void urlPrefixesBaseWhenConfigured() {
        String url = BlueMapUrl.url("http://127.0.0.1:8100/", "world", 1, 2, 3, 90, -15);
        assertTrue(url.startsWith("http://127.0.0.1:8100/#world:"));
        assertTrue(url.endsWith(":0:0:free"));
    }
}
