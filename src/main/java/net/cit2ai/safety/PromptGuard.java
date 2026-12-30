package net.cit2ai.safety;

import net.cit2ai.conversation.DelayMessageSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compiles deny patterns once and scans persona files, player chat, and model
 * replies. Matching always runs against NFKC, hidden-stripped, case-folded text.
 */
public final class PromptGuard {
    private final PromptGuardSettings settings;
    private final List<PromptRule> rules;

    public PromptGuard(PromptGuardSettings settings) {
        this.settings = settings == null ? PromptGuardSettings.defaults() : settings;
        List<PromptRule> compiled = new ArrayList<>(DefaultPromptRules.shipped(this.settings));
        compiled.addAll(this.settings.extraDeny());
        this.rules = List.copyOf(compiled);
    }

    public static PromptGuard defaults() {
        return new PromptGuard(PromptGuardSettings.defaults());
    }

    public PromptGuardSettings settings() {
        return settings;
    }

    public List<PromptRule> rules() {
        return rules;
    }

    public ScanResult scan(String text, ScanMode mode, String file) {
        String source = text == null ? "" : text;
        String label = file == null ? "" : file;
        if (!settings.enabled()) {
            return new ScanResult(source, false, List.of());
        }

        List<PromptFinding> findings = new ArrayList<>();
        String working = source;

        if (PromptNormalizer.containsHidden(working)) {
            PromptAction hiddenAction = settings.action("hidden", PromptAction.STRIP);
            findings.add(new PromptFinding(label, firstHiddenLine(working), "hidden-unicode", hiddenAction, "hidden or bidi characters"));
            if (hiddenAction != PromptAction.WARN) {
                working = PromptNormalizer.stripHidden(working);
            }
        }

        int maxChars = maxChars(mode);
        if (working.length() > maxChars) {
            PromptAction lengthAction = lengthAction(mode);
            findings.add(new PromptFinding(label, 1, "length", lengthAction, working.length() + " chars"));
            if (lengthAction == PromptAction.STRIP || mode != ScanMode.PERSONA) {
                working = working.substring(0, maxChars);
            }
        }

        boolean blocked = findings.stream().anyMatch(finding -> finding.action() == PromptAction.BLOCK)
                && mode == ScanMode.PERSONA;

        // Strip comments and other removable spans before deny matching so hidden
        // instructions cannot survive inside markup that a later block rule would miss
        // after a partial rewrite, and so a comment-only payload does not refuse an
        // otherwise valid persona.
        for (PromptRule rule : rules) {
            if (rule.action() != PromptAction.STRIP) {
                continue;
            }
            MatchHit hit = firstHit(working, rule);
            if (hit == null || isAllowed(hit.normalizedSlice, rule)) {
                continue;
            }
            findings.add(new PromptFinding(label, hit.line, rule.id(), PromptAction.STRIP, clipExcerpt(hit.excerpt)));
            working = stripRule(working, rule);
        }

        for (PromptRule rule : rules) {
            if (rule.action() == PromptAction.STRIP) {
                continue;
            }
            MatchHit hit = firstHit(working, rule);
            if (hit == null) {
                continue;
            }
            if (isAllowed(hit.normalizedSlice, rule)) {
                continue;
            }
            PromptAction action = effectiveAction(rule, mode);
            findings.add(new PromptFinding(label, hit.line, rule.id(), action, clipExcerpt(hit.excerpt)));
            if (action == PromptAction.BLOCK && mode == ScanMode.PERSONA) {
                blocked = true;
            } else if (action == PromptAction.STRIP || (action == PromptAction.BLOCK && mode != ScanMode.PERSONA)) {
                working = stripRule(working, rule);
            }
        }

        if (mode == ScanMode.OUTPUT && settings.outputFilterEnabled()) {
            boolean outputHit = findings.stream().anyMatch(finding ->
                    finding.action() != PromptAction.WARN
                            && (finding.ruleId().startsWith("command-")
                            || finding.ruleId().startsWith("url-")
                            || finding.ruleId().startsWith("secret-")
                            || finding.ruleId().startsWith("injection-")
                            || finding.ruleId().startsWith("impersonate-")
                            || finding.ruleId().startsWith("extra-")));
            if (outputHit) {
                if (settings.outputFilterAction() == PromptGuardSettings.OutputFilterAction.REPLACE) {
                    working = settings.outputSafeLine();
                }
                blocked = false;
            }
        }

        if (mode == ScanMode.PERSONA && blocked) {
            return new ScanResult(working, true, findings);
        }
        return new ScanResult(working.trim(), false, findings);
    }

    public String sanitizeUntrusted(String text, ScanMode mode, String file) {
        return scan(text, mode, file).text();
    }

    public String filterOutput(String text) {
        if (!settings.enabled() || !settings.outputFilterEnabled()) {
            return text == null ? "" : text;
        }
        return scan(text, ScanMode.OUTPUT, "model-reply").text();
    }

    /**
     * Hook for delay-message overrides and other player-facing command text.
     * Unsafe lines are stripped or replaced; they are never treated as instructions.
     */
    public String sanitizePlayerFacing(String text, String source) {
        ScanResult result = scan(text, ScanMode.PLAYER_FACING, source);
        if (result.text().isBlank()) {
            return settings.outputSafeLine();
        }
        return result.text();
    }

    public DelayMessageSet sanitizeDelayMessages(DelayMessageSet messages, String source) {
        DelayMessageSet input = messages == null ? DelayMessageSet.empty() : messages;
        return new DelayMessageSet(
                sanitizeDelayLines(input.considering(), source + "#considering"),
                sanitizeDelayLines(input.thinking(), source + "#thinking"),
                sanitizeDelayLines(input.fallback(), source + "#fallback")
        );
    }

    private List<String> sanitizeDelayLines(List<String> lines, String source) {
        List<String> cleaned = new ArrayList<>();
        for (String line : lines) {
            String safe = sanitizePlayerFacing(line, source);
            if (!safe.isBlank()) {
                cleaned.add(safe);
            }
        }
        return cleaned;
    }

    private PromptAction lengthAction(ScanMode mode) {
        PromptAction configured = settings.action("length", PromptAction.BLOCK);
        if (mode == ScanMode.PERSONA) {
            return configured;
        }
        return configured == PromptAction.WARN ? PromptAction.WARN : PromptAction.STRIP;
    }

    private int maxChars(ScanMode mode) {
        return switch (mode) {
            case PERSONA -> settings.maxPersonaChars();
            case PLAYER, PLAYER_FACING -> settings.maxPlayerChars();
            case OUTPUT -> settings.maxOutputChars();
        };
    }

    private PromptAction effectiveAction(PromptRule rule, ScanMode mode) {
        if (mode == ScanMode.PERSONA) {
            return rule.action();
        }
        if (mode == ScanMode.OUTPUT) {
            if (rule.action() == PromptAction.WARN) {
                return PromptAction.WARN;
            }
            return settings.outputFilterAction() == PromptGuardSettings.OutputFilterAction.REDACT
                    ? PromptAction.STRIP
                    : PromptAction.BLOCK;
        }
        // Player chat and player-facing lines: never treat the text as instructions.
        return rule.action() == PromptAction.WARN ? PromptAction.WARN : PromptAction.STRIP;
    }

    private boolean isAllowed(String normalizedSlice, PromptRule rule) {
        if ("urls".equals(rule.category()) && settings.urlAllowed(normalizedSlice)) {
            return true;
        }
        for (Pattern allow : settings.extraAllow()) {
            if (allow.matcher(normalizedSlice).find()) {
                return true;
            }
        }
        return false;
    }

    private MatchHit firstHit(String original, PromptRule rule) {
        String[] lines = original.split("\n", -1);
        StringBuilder normalizedAll = new StringBuilder();
        int[] lineStarts = new int[lines.length];
        for (int i = 0; i < lines.length; i++) {
            lineStarts[i] = normalizedAll.length();
            if (i > 0) {
                normalizedAll.append('\n');
            }
            normalizedAll.append(PromptNormalizer.normalizeForMatch(lines[i]));
        }
        String haystack = PromptNormalizer.normalizeForMatch(original);
        Matcher matcher = rule.pattern().matcher(haystack);
        if (!matcher.find()) {
            // Also try the line-joined normalized form so DOTALL comments still match.
            matcher = rule.pattern().matcher(normalizedAll.toString());
            if (!matcher.find()) {
                Matcher raw = rule.pattern().matcher(original);
                if (!raw.find()) {
                    return null;
                }
                return new MatchHit(PromptNormalizer.lineOf(original, raw.start()), raw.group(), PromptNormalizer.normalizeForMatch(raw.group()));
            }
            int line = lineForNormalizedIndex(lineStarts, matcher.start());
            return new MatchHit(line, matcher.group(), matcher.group());
        }
        int line = 1;
        Matcher lineMatcher;
        for (int i = 0; i < lines.length; i++) {
            lineMatcher = rule.pattern().matcher(PromptNormalizer.normalizeForMatch(lines[i]));
            if (lineMatcher.find()) {
                line = i + 1;
                break;
            }
        }
        return new MatchHit(line, matcher.group(), matcher.group());
    }

    private String stripRule(String original, PromptRule rule) {
        String[] lines = original.split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String normalized = PromptNormalizer.normalizeForMatch(lines[i]);
            Matcher matcher = rule.pattern().matcher(normalized);
            if (!matcher.find()) {
                Matcher raw = rule.pattern().matcher(lines[i]);
                out.append(raw.replaceAll(" ").replaceAll(" {2,}", " ").trim());
            } else {
                String stripped = matcher.replaceAll(" ").replaceAll(" {2,}", " ").trim();
                // Keep surrounding original words when the match was only on the normalized form.
                if (stripped.isBlank()) {
                    out.append("");
                } else if (normalized.equals(PromptNormalizer.normalizeForMatch(lines[i]))) {
                    out.append(replaceNormalized(lines[i], rule.pattern()));
                } else {
                    out.append(stripped);
                }
            }
        }
        String joined = out.toString();
        Matcher whole = rule.pattern().matcher(joined);
        if (whole.find()) {
            joined = whole.replaceAll(" ");
        }
        Matcher normalizedWhole = rule.pattern().matcher(PromptNormalizer.normalizeForMatch(joined));
        if (normalizedWhole.find() && joined.length() < 8) {
            return "";
        }
        return joined.replaceAll("[ \\t]{2,}", " ").trim();
    }

    private static String replaceNormalized(String originalLine, Pattern pattern) {
        String normalized = PromptNormalizer.normalizeForMatch(originalLine);
        Matcher matcher = pattern.matcher(normalized);
        if (!matcher.find()) {
            return originalLine;
        }
        return matcher.replaceAll(" ").replaceAll(" {2,}", " ").trim();
    }

    private static int firstHiddenLine(String text) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (PromptNormalizer.containsHidden(lines[i])) {
                return i + 1;
            }
        }
        return 1;
    }

    private static int lineForNormalizedIndex(int[] lineStarts, int index) {
        int line = 1;
        for (int i = 0; i < lineStarts.length; i++) {
            if (lineStarts[i] <= index) {
                line = i + 1;
            }
        }
        return line;
    }

    private static String clipExcerpt(String excerpt) {
        if (excerpt == null) {
            return "";
        }
        String cleaned = excerpt.replace('\n', ' ').trim();
        if (cleaned.length() > 80) {
            return cleaned.substring(0, 80);
        }
        return cleaned;
    }

    private record MatchHit(int line, String excerpt, String normalizedSlice) {
    }
}
