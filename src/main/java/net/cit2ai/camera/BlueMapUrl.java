package net.cit2ai.camera;

import java.util.Locale;

/**
 * BlueMap free-flight hash:
 * {@code #map:x:y:z:0:rotation:angle:0:0:free}
 * with {@code rotation = yaw + pi} normalized and {@code angle = pi/2 - pitch}, both in radians.
 */
public final class BlueMapUrl {
    private BlueMapUrl() {
    }

    public static double rotationRadians(double yawDegrees) {
        return normalizeRadians(Math.toRadians(yawDegrees) + Math.PI);
    }

    public static double angleRadians(double pitchDegrees) {
        return (Math.PI / 2.0) - Math.toRadians(pitchDegrees);
    }

    public static double normalizeRadians(double radians) {
        double twoPi = Math.PI * 2.0;
        double wrapped = radians % twoPi;
        if (wrapped < 0) {
            wrapped += twoPi;
        }
        return wrapped;
    }

    public static String hash(String map, double x, double y, double z, double yawDegrees, double pitchDegrees) {
        String mapId = map == null || map.isBlank() ? "world" : map.trim();
        return "#" + mapId
                + ":" + format(x)
                + ":" + format(y)
                + ":" + format(z)
                + ":0:"
                + formatAngle(rotationRadians(yawDegrees))
                + ":"
                + formatAngle(angleRadians(pitchDegrees))
                + ":0:0:free";
    }

    public static String url(String baseUrl, String map, double x, double y, double z, double yawDegrees, double pitchDegrees) {
        String hash = hash(map, x, y, z, yawDegrees, pitchDegrees);
        if (baseUrl == null || baseUrl.isBlank()) {
            return hash;
        }
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return trimmed + "/" + hash;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String formatAngle(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
