package net.cit2ai.safety;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.logging.Logger;

public final class PromptGuardSettings {
    public enum BlockedPersonaMode {
        FALLBACK,
        SILENT
    }

    public enum IntegrityMismatchAction {
        BLOCK,
        WARN
    }

    public enum OutputFilterAction {
        REDACT,
        REPLACE
    }

    private final boolean enabled;
    private final int maxPersonaChars;
    private final int maxPlayerChars;
    private final int maxOutputChars;
    private final boolean integrityEnabled;
    private final IntegrityMismatchAction integrityMismatchAction;
    private final String manifestFileName;
    private final BlockedPersonaMode blockedPersonaMode;
    private final boolean outputFilterEnabled;
    private final OutputFilterAction outputFilterAction;
    private final String outputSafeLine;
    private final List<String> urlAllowlist;
    private final Map<String, PromptAction> categoryActions;
    private final List<PromptRule> extraDeny;
    private final List<Pattern> extraAllow;
    private final boolean checkFilePermissions;

    public PromptGuardSettings(
            boolean enabled,
            int maxPersonaChars,
            int maxPlayerChars,
            int maxOutputChars,
            boolean integrityEnabled,
            IntegrityMismatchAction integrityMismatchAction,
            String manifestFileName,
            BlockedPersonaMode blockedPersonaMode,
            boolean outputFilterEnabled,
            OutputFilterAction outputFilterAction,
            String outputSafeLine,
            List<String> urlAllowlist,
            Map<String, PromptAction> categoryActions,
            List<PromptRule> extraDeny,
            List<Pattern> extraAllow,
            boolean checkFilePermissions
    ) {
        this.enabled = enabled;
        this.maxPersonaChars = Math.max(256, maxPersonaChars);
        this.maxPlayerChars = Math.max(32, maxPlayerChars);
        this.maxOutputChars = Math.max(32, maxOutputChars);
        this.integrityEnabled = integrityEnabled;
        this.integrityMismatchAction = integrityMismatchAction == null
                ? IntegrityMismatchAction.BLOCK : integrityMismatchAction;
        this.manifestFileName = manifestFileName == null || manifestFileName.isBlank()
                ? ".trusted.json" : manifestFileName.trim();
        this.blockedPersonaMode = blockedPersonaMode == null ? BlockedPersonaMode.FALLBACK : blockedPersonaMode;
        this.outputFilterEnabled = outputFilterEnabled;
        this.outputFilterAction = outputFilterAction == null ? OutputFilterAction.REPLACE : outputFilterAction;
        this.outputSafeLine = outputSafeLine == null || outputSafeLine.isBlank()
                ? "I'd rather not say that." : outputSafeLine.trim();
        this.urlAllowlist = List.copyOf(urlAllowlist == null ? List.of() : urlAllowlist);
        this.categoryActions = Map.copyOf(categoryActions == null ? Map.of() : categoryActions);
        this.extraDeny = List.copyOf(extraDeny == null ? List.of() : extraDeny);
        this.extraAllow = List.copyOf(extraAllow == null ? List.of() : extraAllow);
        this.checkFilePermissions = checkFilePermissions;
    }

    public static PromptGuardSettings defaults() {
        return new PromptGuardSettings(
                true,
                8000,
                500,
                400,
                true,
                IntegrityMismatchAction.BLOCK,
                ".trusted.json",
                BlockedPersonaMode.FALLBACK,
                true,
                OutputFilterAction.REPLACE,
                "I'd rather not say that.",
                List.of(),
                defaultActions(),
                List.of(),
                List.of(),
                true
        );
    }

    public static PromptGuardSettings from(FileConfiguration config) {
        return from(config, Logger.getLogger("cit2ai"));
    }

    public static PromptGuardSettings from(FileConfiguration config, Logger logger) {
        if (config == null) {
            return defaults();
        }
        Map<String, PromptAction> actions = defaultActions();
        ConfigurationSection rules = config.getConfigurationSection("prompt-guard.rules");
        if (rules != null) {
            for (String key : rules.getKeys(false)) {
                actions.put(key.toLowerCase(Locale.ROOT), PromptAction.fromConfig(rules.getString(key), actions.getOrDefault(key, PromptAction.BLOCK)));
            }
        }
        return new PromptGuardSettings(
                config.getBoolean("prompt-guard.enabled", true),
                config.getInt("prompt-guard.max-persona-chars", 8000),
                config.getInt("prompt-guard.max-player-chars", 500),
                config.getInt("prompt-guard.max-output-chars", 400),
                config.getBoolean("prompt-guard.integrity.enabled", true),
                parseMismatch(config.getString("prompt-guard.integrity.mismatch-action", "block")),
                config.getString("prompt-guard.integrity.manifest", ".trusted.json"),
                parseBlocked(config.getString("prompt-guard.blocked-persona", "fallback")),
                config.getBoolean("prompt-guard.output-filter.enabled", true),
                parseOutput(config.getString("prompt-guard.output-filter.action", "replace")),
                config.getString("prompt-guard.output-filter.safe-line", "I'd rather not say that."),
                lowerList(config.getStringList("prompt-guard.url-allowlist")),
                actions,
                readExtraDeny(config, logger),
                readExtraAllow(config, logger),
                config.getBoolean("prompt-guard.check-file-permissions", true)
        );
    }

    public PromptAction action(String category, PromptAction fallback) {
        return categoryActions.getOrDefault(category, fallback);
    }

    public boolean enabled() { return enabled; }
    public int maxPersonaChars() { return maxPersonaChars; }
    public int maxPlayerChars() { return maxPlayerChars; }
    public int maxOutputChars() { return maxOutputChars; }
    public boolean integrityEnabled() { return integrityEnabled; }
    public IntegrityMismatchAction integrityMismatchAction() { return integrityMismatchAction; }
    public String manifestFileName() { return manifestFileName; }
    public BlockedPersonaMode blockedPersonaMode() { return blockedPersonaMode; }
    public boolean outputFilterEnabled() { return outputFilterEnabled; }
    public OutputFilterAction outputFilterAction() { return outputFilterAction; }
    public String outputSafeLine() { return outputSafeLine; }
    public List<String> urlAllowlist() { return urlAllowlist; }
    public Map<String, PromptAction> categoryActions() { return categoryActions; }
    public List<PromptRule> extraDeny() { return extraDeny; }
    public List<Pattern> extraAllow() { return extraAllow; }
    public boolean checkFilePermissions() { return checkFilePermissions; }

    public boolean urlAllowed(String match) {
        if (match == null || urlAllowlist.isEmpty()) {
            return false;
        }
        String host = hostOf(match);
        if (host.isBlank()) {
            return false;
        }
        for (String allowed : urlAllowlist) {
            if (allowed.isBlank()) {
                continue;
            }
            String allowedHost = hostOf(allowed);
            if (allowedHost.isBlank()) {
                allowedHost = allowed;
            }
            if (host.equals(allowedHost) || host.endsWith("." + allowedHost)) {
                return true;
            }
        }
        return false;
    }

    static String hostOf(String match) {
        String value = match.trim().toLowerCase(Locale.ROOT);
        int scheme = value.indexOf("://");
        if (scheme >= 0) {
            value = value.substring(scheme + 3);
        }
        int slash = indexOfAny(value, '/', '?', '#');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        int at = value.lastIndexOf('@');
        if (at >= 0) {
            value = value.substring(at + 1);
        }
        int colon = value.indexOf(':');
        if (colon >= 0 && value.indexOf(']') < 0) {
            value = value.substring(0, colon);
        }
        if (value.startsWith("www.")) {
            value = value.substring(4);
        }
        return value;
    }

    private static int indexOfAny(String value, char... chars) {
        int best = -1;
        for (char ch : chars) {
            int index = value.indexOf(ch);
            if (index >= 0 && (best < 0 || index < best)) {
                best = index;
            }
        }
        return best;
    }

    private static Map<String, PromptAction> defaultActions() {
        Map<String, PromptAction> actions = new LinkedHashMap<>();
        actions.put("injection", PromptAction.BLOCK);
        actions.put("commands", PromptAction.BLOCK);
        actions.put("urls", PromptAction.BLOCK);
        actions.put("secrets", PromptAction.BLOCK);
        actions.put("hidden", PromptAction.STRIP);
        actions.put("comments", PromptAction.STRIP);
        actions.put("base64", PromptAction.WARN);
        actions.put("impersonation", PromptAction.BLOCK);
        actions.put("length", PromptAction.BLOCK);
        return actions;
    }

    private static List<PromptRule> readExtraDeny(FileConfiguration config, Logger logger) {
        List<PromptRule> rules = new ArrayList<>();
        List<?> raw = config.getList("prompt-guard.extra-deny");
        if (raw == null) {
            return rules;
        }
        int index = 0;
        for (Object entry : raw) {
            index++;
            try {
                if (entry instanceof String pattern) {
                    rules.add(compileExtra("extra-deny-" + index, pattern, PromptAction.BLOCK));
                } else if (entry instanceof Map<?, ?> map) {
                    String id = stringVal(map.get("id"), "extra-deny-" + index);
                    String pattern = stringVal(map.get("pattern"), "");
                    PromptAction action = PromptAction.fromConfig(stringVal(map.get("action"), "block"), PromptAction.BLOCK);
                    if (!pattern.isBlank()) {
                        rules.add(compileExtra(id, pattern, action));
                    }
                }
            } catch (PatternSyntaxException ex) {
                if (logger != null) {
                    logger.warning("Ignoring invalid prompt-guard extra-deny pattern #" + index + ": " + ex.getMessage());
                }
            }
        }
        return rules;
    }

    private static List<Pattern> readExtraAllow(FileConfiguration config, Logger logger) {
        List<Pattern> patterns = new ArrayList<>();
        int index = 0;
        for (String raw : config.getStringList("prompt-guard.extra-allow")) {
            index++;
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                patterns.add(Pattern.compile(raw, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL));
            } catch (PatternSyntaxException ex) {
                if (logger != null) {
                    logger.warning("Ignoring invalid prompt-guard extra-allow pattern #" + index + ": " + ex.getMessage());
                }
            }
        }
        return patterns;
    }

    private static PromptRule compileExtra(String id, String pattern, PromptAction action) {
        return new PromptRule(
                id,
                "custom",
                Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL),
                action,
                false
        );
    }

    private static String stringVal(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    private static List<String> lowerList(List<String> values) {
        List<String> out = new ArrayList<>();
        if (values != null) {
            for (String value : values) {
                if (value != null && !value.isBlank()) {
                    out.add(value.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    private static IntegrityMismatchAction parseMismatch(String raw) {
        if (raw != null && raw.trim().equalsIgnoreCase("warn")) {
            return IntegrityMismatchAction.WARN;
        }
        return IntegrityMismatchAction.BLOCK;
    }

    private static BlockedPersonaMode parseBlocked(String raw) {
        if (raw != null && raw.trim().equalsIgnoreCase("silent")) {
            return BlockedPersonaMode.SILENT;
        }
        return BlockedPersonaMode.FALLBACK;
    }

    private static OutputFilterAction parseOutput(String raw) {
        if (raw != null && raw.trim().equalsIgnoreCase("redact")) {
            return OutputFilterAction.REDACT;
        }
        return OutputFilterAction.REPLACE;
    }
}
