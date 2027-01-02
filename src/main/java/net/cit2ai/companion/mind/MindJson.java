package net.cit2ai.companion.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MindJson {
    public record ExtractedMemory(String text, double importance, String kind) {
        public ExtractedMemory {
            text = text == null ? "" : text.trim();
            importance = TraitSpec.clamp(importance, 1.0, 10.0);
            kind = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
        }
    }

    public record MergeDraft(List<Long> ids, String text, double importance) {
        public MergeDraft {
            ids = ids == null ? List.of() : List.copyOf(ids);
            text = text == null ? "" : text.trim();
            importance = TraitSpec.clamp(importance, 1.0, 10.0);
        }
    }

    public record Reflection(
            String summary,
            String tone,
            Double trust,
            Double affinity,
            Map<String, Double> traitDeltas,
            List<Long> dropIds,
            List<MergeDraft> merges
    ) {
        public Reflection {
            summary = summary == null ? "" : summary.trim();
            tone = tone == null ? "" : tone.trim();
            traitDeltas = traitDeltas == null ? Map.of() : Map.copyOf(traitDeltas);
            dropIds = dropIds == null ? List.of() : List.copyOf(dropIds);
            merges = merges == null ? List.of() : List.copyOf(merges);
        }

        public boolean usable() {
            return !summary.isBlank() || !traitDeltas.isEmpty() || !dropIds.isEmpty() || !merges.isEmpty()
                    || trust != null || affinity != null || !tone.isBlank();
        }
    }

    private MindJson() {
    }

    public static List<ExtractedMemory> parseExtract(String raw) {
        JsonObject root = object(raw);
        if (root == null) {
            return List.of();
        }
        JsonArray memories = array(root, "memories");
        if (memories == null) {
            return List.of();
        }
        List<ExtractedMemory> out = new ArrayList<>();
        for (JsonElement element : memories) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            String text = string(item, "text");
            if (text.isBlank()) {
                text = string(item, "content");
            }
            if (text.isBlank() || text.length() > 400) {
                continue;
            }
            out.add(new ExtractedMemory(text, number(item, "importance", 5.0), string(item, "kind")));
        }
        return List.copyOf(out);
    }

    public static Reflection parseReflection(String raw) {
        JsonObject root = object(raw);
        if (root == null) {
            return new Reflection("", "", null, null, Map.of(), List.of(), List.of());
        }
        JsonObject relationship = root.has("relationship") && root.get("relationship").isJsonObject()
                ? root.getAsJsonObject("relationship")
                : root;
        String summary = firstNonBlank(string(relationship, "summary"), string(root, "summary"));
        String tone = firstNonBlank(string(relationship, "tone"), string(root, "tone"));
        Double trust = optionalNumber(relationship, "trust");
        if (trust == null) {
            trust = optionalNumber(root, "trust");
        }
        Double affinity = optionalNumber(relationship, "affinity");
        if (affinity == null) {
            affinity = optionalNumber(root, "affinity");
        }
        Map<String, Double> deltas = new LinkedHashMap<>();
        JsonObject traits = root.has("traits") && root.get("traits").isJsonObject()
                ? root.getAsJsonObject("traits")
                : root.has("trait_deltas") && root.get("trait_deltas").isJsonObject()
                ? root.getAsJsonObject("trait_deltas")
                : null;
        if (traits != null) {
            for (Map.Entry<String, JsonElement> entry : traits.entrySet()) {
                if (entry.getValue() != null && entry.getValue().isJsonPrimitive()
                        && entry.getValue().getAsJsonPrimitive().isNumber()) {
                    deltas.put(entry.getKey().trim().toLowerCase(Locale.ROOT), entry.getValue().getAsDouble());
                }
            }
        }
        List<Long> drop = new ArrayList<>();
        JsonObject memories = root.has("memories") && root.get("memories").isJsonObject()
                ? root.getAsJsonObject("memories")
                : null;
        JsonArray dropArray = memories != null ? array(memories, "drop") : array(root, "drop");
        if (dropArray != null) {
            for (JsonElement element : dropArray) {
                Long id = asLong(element);
                if (id != null) {
                    drop.add(id);
                }
            }
        }
        List<MergeDraft> merges = new ArrayList<>();
        JsonArray mergeArray = memories != null ? array(memories, "merge") : array(root, "merge");
        if (mergeArray != null) {
            for (JsonElement element : mergeArray) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                JsonObject item = element.getAsJsonObject();
                List<Long> ids = new ArrayList<>();
                JsonArray idArray = array(item, "ids");
                if (idArray != null) {
                    for (JsonElement idElement : idArray) {
                        Long id = asLong(idElement);
                        if (id != null) {
                            ids.add(id);
                        }
                    }
                }
                String text = string(item, "text");
                if (ids.size() >= 2 && !text.isBlank()) {
                    merges.add(new MergeDraft(ids, text, number(item, "importance", 5.0)));
                }
            }
        }
        if (summary.length() > 800) {
            summary = summary.substring(0, 800);
        }
        return new Reflection(summary, tone, trust, affinity, deltas, drop, merges);
    }

    public static String stripFence(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstNl = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNl > 0 && lastFence > firstNl) {
                text = text.substring(firstNl + 1, lastFence).trim();
            }
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    private static JsonObject object(String raw) {
        String text = stripFence(raw);
        if (text.isBlank()) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (JsonSyntaxException | IllegalStateException ex) {
            return null;
        }
    }

    private static JsonArray array(JsonObject object, String key) {
        if (object == null || !object.has(key) || !object.get(key).isJsonArray()) {
            return null;
        }
        return object.getAsJsonArray(key);
    }

    private static String string(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
            return "";
        }
        try {
            return object.get(key).getAsString().trim();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    private static double number(JsonObject object, String key, double fallback) {
        Double value = optionalNumber(object, key);
        return value == null ? fallback : value;
    }

    private static Double optionalNumber(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
            return null;
        }
        try {
            return object.get(key).getAsDouble();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static Long asLong(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? (second == null ? "" : second) : first;
    }
}
