package net.cit2ai.safety;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Canonicalizes text before deny-pattern matching so common obfuscation
 * (compatibility glyphs, zero-width joiners, mixed case) does not hide a hit.
 */
public final class PromptNormalizer {
    private static final Pattern ZERO_WIDTH = Pattern.compile(
            "[\\u00AD\\u034F\\u061C\\u115F\\u1160\\u17B4\\u17B5\\u180B-\\u180E\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\u3164\\uFE00-\\uFE0F\\uFEFF\\uFFA0]"
    );
    private static final Pattern BIDI_AND_CONTROLS = Pattern.compile(
            "[\\p{Cc}&&[^\\n\\t\\r]]|[\\u202A-\\u202E\\u2066-\\u2069]"
    );
    private static final Pattern COLLAPSE_SPACE = Pattern.compile("[ \\t\\x0B\\f]+");

    private PromptNormalizer() {
    }

    public static String stripHidden(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String withoutHidden = ZERO_WIDTH.matcher(text).replaceAll("");
        return BIDI_AND_CONTROLS.matcher(withoutHidden).replaceAll("");
    }

    public static boolean containsHidden(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return ZERO_WIDTH.matcher(text).find() || BIDI_AND_CONTROLS.matcher(text).find();
    }

    public static String normalizeForMatch(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC);
        String stripped = stripHidden(nfkc);
        String folded = stripped.toLowerCase(Locale.ROOT);
        return COLLAPSE_SPACE.matcher(folded).replaceAll(" ").trim();
    }

    public static int lineOf(String text, int index) {
        if (text == null || index <= 0) {
            return 1;
        }
        int line = 1;
        int limit = Math.min(index, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
