package net.cit2ai.avatar;

import java.util.Locale;
import java.util.Optional;

public final class LocationParser {
    private LocationParser() {
    }

    public record Target(
            String world,
            Double x,
            Double y,
            Double z,
            Float yaw,
            Float pitch,
            String player
    ) {
        public boolean hasPosition() {
            return x != null && y != null && z != null;
        }

        public boolean hasLook() {
            return yaw != null && pitch != null;
        }
    }

    public static Optional<Target> parse(String defaultWorld, String[] args, int start) {
        if (args == null || start >= args.length) {
            return Optional.empty();
        }
        int index = start;
        String player = null;
        String world = defaultWorld;
        if (index < args.length && !isNumber(args[index]) && !looksLikeLookOnly(args, index)) {
            if (index + 1 < args.length && isNumber(args[index + 1])) {
                world = args[index];
                index++;
            } else if (index + 1 >= args.length) {
                player = args[index];
                return Optional.of(new Target(world, null, null, null, null, null, player));
            }
        }
        if (index + 1 < args.length && isNumber(args[index]) && isNumber(args[index + 1]) && (index + 2 >= args.length || !isNumber(args[index + 2]))) {
            float yaw = Float.parseFloat(args[index]);
            float pitch = Float.parseFloat(args[index + 1]);
            return Optional.of(new Target(world, null, null, null, yaw, pitch, null));
        }
        if (index + 2 >= args.length || !isNumber(args[index]) || !isNumber(args[index + 1]) || !isNumber(args[index + 2])) {
            return Optional.empty();
        }
        double x = Double.parseDouble(args[index]);
        double y = Double.parseDouble(args[index + 1]);
        double z = Double.parseDouble(args[index + 2]);
        index += 3;
        Float yaw = null;
        Float pitch = null;
        if (index + 1 < args.length && isNumber(args[index]) && isNumber(args[index + 1])) {
            yaw = Float.parseFloat(args[index]);
            pitch = Float.parseFloat(args[index + 1]);
        }
        return Optional.of(new Target(world, x, y, z, yaw, pitch, null));
    }

    public static boolean isNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            Double.parseDouble(raw);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static boolean looksLikeLookOnly(String[] args, int index) {
        return index + 1 < args.length && isNumber(args[index]) && isNumber(args[index + 1])
                && (index + 2 >= args.length || !isNumber(args[index + 2]));
    }

    public static String normalizeWorld(String world, String fallback) {
        if (world != null && !world.isBlank()) {
            return world.trim();
        }
        return fallback == null ? "" : fallback.trim();
    }

    public static String actionName(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
