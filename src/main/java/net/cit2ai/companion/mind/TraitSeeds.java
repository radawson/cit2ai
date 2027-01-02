package net.cit2ai.companion.mind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads optional trait seeds from personality-file front matter.
 */
public final class TraitSeeds {
    private TraitSeeds() {
    }

    public static Map<String, Double> fromPersonality(String raw, List<TraitSpec> specs) {
        Map<String, Double> seeds = new LinkedHashMap<>();
        Map<String, Boolean> known = new LinkedHashMap<>();
        if (specs != null) {
            for (TraitSpec spec : specs) {
                known.put(spec.name(), Boolean.TRUE);
            }
        }
        String yaml = frontMatter(raw);
        if (yaml.isBlank()) {
            return seeds;
        }
        boolean inTraits = false;
        for (String rawLine : yaml.split("\n", -1)) {
            String line = stripComment(rawLine).trim();
            if (line.isBlank()) {
                continue;
            }
            int indent = indentOf(rawLine);
            if (indent == 0) {
                inTraits = line.equals("traits:") || line.equals("trait-seeds:");
                continue;
            }
            if (!inTraits || !line.contains(":")) {
                continue;
            }
            int colon = line.indexOf(':');
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = unquote(line.substring(colon + 1).trim());
            if (name.isBlank() || value.isBlank() || !known.containsKey(name)) {
                continue;
            }
            try {
                seeds.put(name, Double.parseDouble(value));
            } catch (NumberFormatException ignored) {
                // Keep the configured seed when the file value is not numeric.
            }
        }
        return seeds;
    }

    public static List<TraitSpec> apply(List<TraitSpec> specs, Map<String, Double> seeds) {
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        return specs.stream()
                .map(spec -> new TraitSpec(
                        spec.name(),
                        seeds != null && seeds.containsKey(spec.name()) ? seeds.get(spec.name()) : spec.seed(),
                        spec.min(),
                        spec.max()
                ))
                .toList();
    }

    static String frontMatter(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n");
        if (!text.startsWith("---\n")) {
            return "";
        }
        int close = text.indexOf("\n---", 3);
        if (close < 0) {
            return "";
        }
        return close <= 4 ? "" : text.substring(4, close);
    }

    private static String stripComment(String line) {
        int hash = line.indexOf('#');
        return hash < 0 ? line : line.substring(0, hash);
    }

    private static int indentOf(String line) {
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') {
            indent++;
        }
        return indent;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }
}
