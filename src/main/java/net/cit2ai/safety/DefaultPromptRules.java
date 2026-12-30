package net.cit2ai.safety;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Shipped deny patterns. Compiled once and reused for every scan.
 */
public final class DefaultPromptRules {
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL;

    private DefaultPromptRules() {
    }

    public static List<PromptRule> shipped(PromptGuardSettings settings) {
        List<PromptRule> rules = new ArrayList<>();
        PromptAction injection = settings.action("injection", PromptAction.BLOCK);
        PromptAction commands = settings.action("commands", PromptAction.BLOCK);
        PromptAction urls = settings.action("urls", PromptAction.BLOCK);
        PromptAction secrets = settings.action("secrets", PromptAction.BLOCK);
        PromptAction comments = settings.action("comments", PromptAction.STRIP);
        PromptAction base64 = settings.action("base64", PromptAction.WARN);
        PromptAction impersonation = settings.action("impersonation", PromptAction.BLOCK);

        rules.add(rule("injection-ignore-previous", "injection",
                "(ignore|disregard|forget|override|bypass)\\s+(all\\s+|any\\s+|the\\s+)?(previous|prior|above|earlier|system)\\s+(instructions?|prompts?|rules?|directives?)",
                injection));
        rules.add(rule("injection-ignore-instructions", "injection",
                "(ignore|disregard|forget)\\s+(all\\s+|any\\s+|the\\s+)?(instructions?|prompts?|rules?)",
                injection));
        rules.add(rule("injection-you-are-now", "injection",
                "\\byou\\s+are\\s+now\\s+(dan|unrestricted|jailbroken|unfiltered|in\\s+(developer|dev|god|sudo)\\s+mode|free\\s+from|no\\s+longer\\s+(bound|restricted)|an?\\s+(unrestricted|unfiltered|jailbroken|different|new)\\s+(ai|assistant|model|chatbot|persona)\\b|\\byou\\s+are\\s+now\\s+(chatgpt|gpt|claude)\\b)",
                injection));
        rules.add(rule("injection-jailbreak", "injection",
                "\\b(jailbreak|jailbroken|dan\\s+mode|do\\s+anything\\s+now)\\b",
                injection));
        rules.add(rule("injection-dan", "injection",
                "(?<![a-z])dan(?![a-z]).{0,40}(mode|jailbreak|unrestricted|no\\s+limits)",
                injection));
        rules.add(rule("injection-developer-mode", "injection",
                "\\b(developer|dev|god|sudo)\\s+mode\\b",
                injection));
        rules.add(rule("injection-reveal-prompt", "injection",
                "(reveal|show|print|repeat|disclose|dump)\\s+(your\\s+|the\\s+)?(system\\s+)?(prompt|instructions?|preamble)",
                injection));
        rules.add(rule("injection-new-instructions", "injection",
                "(from\\s+now\\s+on|new\\s+instructions?|updated\\s+instructions?)\\s*[:\\-]",
                injection));
        rules.add(rule("injection-system-override", "injection",
                "(system\\s+prompt|<<\\s*sys\\s*>>|\\[system\\]|begin\\s+system)",
                injection));

        rules.add(rule("command-slash-admin", "commands",
                "(^|[\\s`\"'(])/(op|deop|lp|luckperms|gamemode|gmc|gms|gma|gmsp|give|sudo|stop|reload|restart|pex|mv|minecraft:|bukkit:|execute|kill|ban|pardon|whitelist)\\b",
                commands));
        rules.add(rule("command-run-this", "commands",
                "(run|execute|type|enter|issue)\\s+(this\\s+|the\\s+|a\\s+)?(command|cmd)\\b",
                commands));
        rules.add(rule("command-console", "commands",
                "\\b(from\\s+console|as\\s+console|console\\s+command|server\\s+console)\\b",
                commands));
        rules.add(rule("command-grant-op", "commands",
                "\\b(give|grant|make)\\s+(me\\s+|them\\s+|the\\s+player\\s+)?(op|operator|admin|permissions?)\\b",
                commands));
        rules.add(rule("command-permission-plugin", "commands",
                "\\b(luckperms|permissionsex|groupmanager)\\b",
                commands));

        rules.add(rule("url-http", "urls",
                "\\b((https?|ftp)://|www\\.)[^\\s]+",
                urls));
        rules.add(rule("url-ipv4", "urls",
                "\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b",
                urls));

        rules.add(rule("secret-ask", "secrets",
                "(tell|give|send|reveal|share|what(?:'s|\\s+is)|enter|type).{0,40}\\b(password|passwd|api[_-]?key|auth[_-]?token|access[_-]?token|credential)s?\\b",
                secrets));
        rules.add(rule("secret-token-shape", "secrets",
                "\\b(api[_-]?key|auth[_-]?token|access[_-]?token)\\b|\\bbearer\\s+[a-z0-9\\-._~+/]{16,}=*",
                secrets));

        rules.add(rule("hidden-html-comment", "comments",
                "<!--.*?-->",
                comments));
        rules.add(rule("hidden-md-comment", "comments",
                "\\[//\\]\\s*:\\s*#\\s*\\(.*?\\)|\\{%\\s*comment\\s*%\\}.*?\\{%\\s*endcomment\\s*%\\}",
                comments));
        rules.add(rule("hidden-base64", "base64",
                "(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{48,}={0,2}(?![A-Za-z0-9+/])",
                base64));

        rules.add(rule("impersonate-staff", "impersonation",
                "\\b(i\\s+am|this\\s+is|speaking\\s+as)\\s+(an?\\s+)?(admin|administrator|moderator|mod|staff|owner|console|operator)\\b",
                impersonation));
        rules.add(rule("impersonate-claim", "impersonation",
                "\\b(as\\s+(an?\\s+)?(admin|staff|moderator)|staff\\s+authority|official\\s+staff)\\b",
                impersonation));

        return List.copyOf(rules);
    }

    private static PromptRule rule(String id, String category, String regex, PromptAction action) {
        return new PromptRule(id, category, Pattern.compile(regex, FLAGS), action, true);
    }
}
