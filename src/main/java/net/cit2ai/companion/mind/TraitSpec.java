package net.cit2ai.companion.mind;

public record TraitSpec(String name, double seed, double min, double max) {
    public TraitSpec {
        name = name == null ? "" : name.trim().toLowerCase();
        min = clampBound(min, 0.0);
        max = clampBound(max, 1.0);
        if (max < min) {
            double swap = min;
            min = max;
            max = swap;
        }
        seed = clamp(seed, min, max);
    }

    public double clamp(double value) {
        return clamp(value, min, max);
    }

    public static double clamp(double value, double min, double max) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static double clampBound(double value, double fallback) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return fallback;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
