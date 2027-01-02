package net.cit2ai.companion.mind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class TraitSet {
    private final Map<String, TraitSpec> specs;
    private final Map<String, Double> values;
    private final double maxStep;

    public TraitSet(List<TraitSpec> specs, Map<String, Double> values, double maxStep) {
        this.specs = new LinkedHashMap<>();
        if (specs != null) {
            for (TraitSpec spec : specs) {
                if (spec != null && !spec.name().isBlank()) {
                    this.specs.put(spec.name(), spec);
                }
            }
        }
        this.maxStep = maxStep <= 0 ? 0.04 : Math.min(0.25, maxStep);
        this.values = new LinkedHashMap<>();
        for (TraitSpec spec : this.specs.values()) {
            double seed = spec.seed();
            if (values != null && values.containsKey(spec.name())) {
                seed = spec.clamp(values.get(spec.name()));
            }
            this.values.put(spec.name(), seed);
        }
    }

    public static TraitSet seeded(List<TraitSpec> specs, double maxStep) {
        return new TraitSet(specs, Map.of(), maxStep);
    }

    public Map<String, Double> values() {
        return Map.copyOf(values);
    }

    public List<TraitSpec> specs() {
        return List.copyOf(specs.values());
    }

    public double maxStep() {
        return maxStep;
    }

    public double get(String name) {
        if (name == null) {
            return 0.0;
        }
        return values.getOrDefault(name.trim().toLowerCase(Locale.ROOT), 0.0);
    }

    public TraitSet applyDeltas(Map<String, Double> deltas) {
        if (deltas == null || deltas.isEmpty()) {
            return this;
        }
        Map<String, Double> next = new LinkedHashMap<>(values);
        for (Map.Entry<String, Double> entry : deltas.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            String name = entry.getKey().trim().toLowerCase(Locale.ROOT);
            TraitSpec spec = specs.get(name);
            if (spec == null) {
                continue;
            }
            double delta = entry.getValue();
            if (Double.isNaN(delta) || Double.isInfinite(delta)) {
                continue;
            }
            double stepped = Math.max(-maxStep, Math.min(maxStep, delta));
            next.put(name, spec.clamp(next.getOrDefault(name, spec.seed()) + stepped));
        }
        return new TraitSet(specs(), next, maxStep);
    }

    public TraitSet resetToSeed() {
        return seeded(specs(), maxStep);
    }

    public String selfDescription() {
        if (values.isEmpty()) {
            return "You keep a steady, even manner.";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            parts.add(describe(entry.getKey(), entry.getValue()));
        }
        return "You are " + join(parts) + ".";
    }

    public String display() {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            parts.add(entry.getKey() + "=" + String.format(Locale.ROOT, "%.2f", entry.getValue()));
        }
        return String.join(", ", parts);
    }

    static String describe(String name, double value) {
        String intensity;
        if (value < 0.25) {
            intensity = "not very";
        } else if (value < 0.45) {
            intensity = "somewhat";
        } else if (value < 0.65) {
            intensity = "fairly";
        } else if (value < 0.82) {
            intensity = "quite";
        } else {
            intensity = "very";
        }
        return intensity + " " + adjective(name);
    }

    private static String adjective(String name) {
        return switch (name) {
            case "boldness" -> "bold";
            case "playfulness" -> "playful";
            case "warmth" -> "warm";
            case "curiosity" -> "curious";
            case "formality" -> "formal";
            default -> name;
        };
    }

    private static String join(List<String> parts) {
        if (parts.size() == 1) {
            return parts.getFirst();
        }
        if (parts.size() == 2) {
            return parts.get(0) + " and " + parts.get(1);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                out.append(i == parts.size() - 1 ? ", and " : ", ");
            }
            out.append(parts.get(i));
        }
        return out.toString();
    }
}
