package net.cit2ai.companion.mind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Derives starter trait values from a personality file. Optional front-matter
 * numbers win; otherwise the prose itself moves each trait off a neutral midpoint.
 */
public final class TraitDeriver {
    private TraitDeriver() {
    }

    public static List<TraitSpec> starter(String personalityRaw, List<TraitSpec> configured) {
        List<TraitSpec> specs = configured == null || configured.isEmpty()
                ? CompanionMindSettings.defaultTraits(0.05, 0.95)
                : configured;
        Map<String, Double> derived = derive(personalityRaw, specs);
        Map<String, Double> explicit = TraitSeeds.fromPersonality(personalityRaw, specs);
        boolean hasFrontMatter = !TraitSeeds.frontMatter(personalityRaw).isBlank()
                && TraitSeeds.frontMatter(personalityRaw).toLowerCase(Locale.ROOT).contains("trait");
        Map<String, Double> seeds = new LinkedHashMap<>();
        for (TraitSpec spec : specs) {
            double value = derived.getOrDefault(spec.name(), spec.seed());
            if (hasFrontMatter && explicit.containsKey(spec.name())) {
                value = explicit.get(spec.name());
            }
            seeds.put(spec.name(), spec.clamp(value));
        }
        return TraitSeeds.apply(specs, seeds);
    }

    public static Map<String, Double> derive(String personalityRaw, List<TraitSpec> specs) {
        String text = body(personalityRaw).toLowerCase(Locale.ROOT);
        Map<String, Double> values = new LinkedHashMap<>();
        if (specs == null) {
            return values;
        }
        for (TraitSpec spec : specs) {
            double value = 0.50;
            value += hits(text, positives(spec.name())) * 0.06;
            value -= hits(text, negatives(spec.name())) * 0.06;
            values.put(spec.name(), spec.clamp(value));
        }
        return values;
    }

    public static String body(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n");
        if (!text.startsWith("---\n")) {
            return text.trim();
        }
        int close = text.indexOf("\n---", 3);
        if (close < 0) {
            return text.trim();
        }
        String body = text.substring(Math.min(text.length(), close + 4));
        return body.startsWith("\n") ? body.substring(1).trim() : body.trim();
    }

    public static String fingerprint(String personalityName, String personalityRaw) {
        String name = personalityName == null ? "" : personalityName.trim().toLowerCase(Locale.ROOT);
        String text = personalityRaw == null ? "" : personalityRaw;
        return name + ":" + Integer.toHexString(text.hashCode());
    }

    private static int hits(String text, String[] words) {
        if (text.isBlank() || words == null) {
            return 0;
        }
        int count = 0;
        for (String word : words) {
            int from = 0;
            while (from < text.length()) {
                int at = text.indexOf(word, from);
                if (at < 0) {
                    break;
                }
                count++;
                from = at + word.length();
            }
        }
        return Math.min(count, 4);
    }

    private static String[] positives(String trait) {
        return switch (trait) {
            case "boldness" -> new String[] {"bold", "brave", "daring", "confident", "adventur", "fearless"};
            case "playfulness" -> new String[] {"playful", "joke", "humor", "humour", "teas", "fun", "mischief", "laugh"};
            case "warmth" -> new String[] {"warm", "friendly", "kind", "gentle", "caring", "helpful", "encourag"};
            case "curiosity" -> new String[] {"curious", "wonder", "notice", "explore", "ask", "landmark", "watch"};
            case "formality" -> new String[] {"formal", "proper", "polite", "courteous", "dignified"};
            default -> new String[] {trait};
        };
    }

    private static String[] negatives(String trait) {
        return switch (trait) {
            case "boldness" -> new String[] {"timid", "shy", "cautious", "hesitant"};
            case "playfulness" -> new String[] {"serious", "solemn", "stern", "grave"};
            case "warmth" -> new String[] {"cold", "distant", "aloof", "curt"};
            case "curiosity" -> new String[] {"incurious", "indifferent"};
            case "formality" -> new String[] {"brief", "casual", "informal", "plain speech", "plainly"};
            default -> new String[0];
        };
    }
}
