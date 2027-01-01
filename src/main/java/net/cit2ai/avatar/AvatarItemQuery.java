package net.cit2ai.avatar;

import java.util.Locale;

/**
 * Bukkit-free item lookup ranks. Exact names beat token matches, and a short
 * word such as {@code stone} does not match a longer token such as
 * {@code cobblestone}.
 */
public final class AvatarItemQuery {
    public static final int NONE = 0;
    public static final int TOKENS = 2;
    public static final int EXACT = 3;

    private AvatarItemQuery() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
    }

    public static int rank(String materialName, String displayLabel, String query) {
        String needle = normalize(query);
        if (needle.isEmpty()) {
            return NONE;
        }
        String material = normalize(materialName);
        String label = normalize(displayLabel);
        if (needle.equals(material) || needle.equals(label)) {
            return EXACT;
        }
        if (tokensMatch(material, needle) || tokensMatch(label, needle)) {
            return TOKENS;
        }
        return NONE;
    }

    static boolean tokensMatch(String haystack, String needle) {
        if (haystack == null || haystack.isEmpty() || needle == null || needle.isEmpty()) {
            return false;
        }
        String[] wanted = needle.split("_+");
        String[] have = haystack.split("_+");
        boolean any = false;
        for (String token : wanted) {
            if (token.isEmpty()) {
                continue;
            }
            any = true;
            boolean found = false;
            for (String candidate : have) {
                if (candidate.equals(token)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return any;
    }
}
