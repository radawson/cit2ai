package net.cit2ai.personality;

import net.cit2ai.safety.PersonaStatus;
import net.cit2ai.safety.PersonalityLoadReport;
import net.cit2ai.safety.PromptAction;
import net.cit2ai.safety.PromptFinding;
import net.cit2ai.safety.PromptGuard;
import net.cit2ai.safety.PromptGuardSettings;
import net.cit2ai.safety.ScanMode;
import net.cit2ai.safety.ScanResult;
import net.cit2ai.safety.TrustedManifest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import net.cit2ai.conversation.DelayMessageSet;

/**
 * Loads reusable personality text from plugins/cit2ai/personalities.
 * File names without the .txt or .md extension are the personality ids.
 */
public final class PersonalityLibrary {
    private final Path folder;
    private volatile Map<String, Personality> personalities = Map.of();
    private volatile Set<String> blocked = Set.of();
    private volatile PersonalityLoadReport lastReport = new PersonalityLoadReport();
    private PromptGuard guard;
    private TrustedManifest manifest;
    private PromptGuardSettings settings = PromptGuardSettings.defaults();
    private Logger logger = Logger.getLogger("cit2ai");

    public PersonalityLibrary(Path folder) {
        this.folder = folder;
    }

    public void attachProtection(PromptGuard guard, TrustedManifest manifest, PromptGuardSettings settings, Logger logger) {
        this.guard = guard;
        this.manifest = manifest;
        this.settings = settings == null ? PromptGuardSettings.defaults() : settings;
        if (logger != null) {
            this.logger = logger;
        }
    }

    public Path folder() {
        return folder;
    }

    public synchronized void reload() {
        try {
            Files.createDirectories(folder);
            if (manifest != null) {
                manifest.load();
            }
            Map<String, Personality> loaded = new LinkedHashMap<>();
            Set<String> refused = ConcurrentHashMap.newKeySet();
            PersonalityLoadReport report = new PersonalityLoadReport();
            boolean firstRun = manifest != null
                    && settings.integrityEnabled()
                    && manifest.needsFirstRunTrust();
            Map<String, String> pendingTrust = new LinkedHashMap<>();
            if (manifest != null && settings.integrityEnabled() && manifest.corrupt()) {
                report.alert("Personality trust manifest is unreadable. Files stay unloaded until the manifest is repaired and /cit2ai persona trust is run.");
                logger.severe("Personality trust manifest " + manifest.path() + " is unreadable. Refusing personality files until it is repaired.");
            } else if (manifest != null && settings.integrityEnabled() && manifest.missingAfterInit()) {
                report.alert("Personality trust manifest is missing after initialization. Files will not be auto-trusted.");
                logger.severe("Personality trust manifest " + manifest.path() + " is missing after initialization. Refusing to auto-trust current files.");
            }

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
                for (Path path : stream) {
                    if (!Files.isRegularFile(path)) {
                        continue;
                    }
                    String fileName = path.getFileName().toString();
                    Optional<String> name = nameFromFile(fileName);
                    if (name.isEmpty()) {
                        continue;
                    }
                    loadOne(path, fileName, name.get(), loaded, refused, report, firstRun, pendingTrust);
                }
            }

            if (firstRun && manifest != null) {
                for (Map.Entry<String, String> entry : pendingTrust.entrySet()) {
                    manifest.put(entry.getKey(), entry.getValue());
                }
                manifest.save();
                report.firstRunTrust(true);
                logger.info("Trusted " + pendingTrust.size()
                        + " existing personality file(s) on first run. Review them, then use /cit2ai persona trust after edits.");
            }

            this.personalities = Collections.unmodifiableMap(loaded);
            this.blocked = Set.copyOf(refused);
            this.lastReport = report;
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to load personality files from " + folder, ex);
        } catch (RuntimeException ex) {
            logger.severe("Unable to load personality files from " + folder + ": " + ex.getMessage());
            this.personalities = Map.of();
            this.blocked = Set.of();
            PersonalityLoadReport report = new PersonalityLoadReport();
            report.alert("Personality files could not be loaded.");
            this.lastReport = report;
        }
    }

    public synchronized List<String> trust(String nameOrAll) {
        List<String> trusted = new ArrayList<>();
        if (guard == null || manifest == null) {
            return trusted;
        }
        try {
            Files.createDirectories(folder);
            manifest.load();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
                for (Path path : stream) {
                    if (!Files.isRegularFile(path)) {
                        continue;
                    }
                    String fileName = path.getFileName().toString();
                    Optional<String> name = nameFromFile(fileName);
                    if (name.isEmpty()) {
                        continue;
                    }
                    if (!"all".equalsIgnoreCase(nameOrAll) && !name.get().equals(normalizeName(nameOrAll))) {
                        continue;
                    }
                    byte[] bytes = Files.readAllBytes(path);
                    String text = new String(bytes, StandardCharsets.UTF_8);
                    ScanResult scan = guard.scan(text, ScanMode.PERSONA, fileName);
                    logFindings(scan.findings());
                    if (scan.blocked()) {
                        logger.warning("Refusing to trust " + fileName + " because validation blocked it.");
                        continue;
                    }
                    manifest.put(fileName, TrustedManifest.sha256(bytes));
                    trusted.add(name.get());
                }
            }
            if (!trusted.isEmpty()) {
                manifest.save();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to trust personality files in " + folder, ex);
        }
        reload();
        return trusted;
    }

    public List<PersonaStatus> verify() {
        return lastReport.statuses();
    }

    public PersonalityLoadReport lastReport() {
        return lastReport;
    }

    public boolean isBlocked(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        return blocked.contains(normalizeName(name));
    }

    public Optional<Personality> find(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(personalities.get(normalizeName(name)));
    }

    public boolean exists(String name) {
        return find(name).isPresent();
    }

    public List<String> names() {
        List<String> names = new ArrayList<>(personalities.keySet());
        names.sort(String::compareTo);
        return names;
    }

    public Map<String, Personality> snapshot() {
        return personalities;
    }

    public static Optional<String> nameFromFile(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txt")) {
            return Optional.of(normalizeName(fileName.substring(0, fileName.length() - 4)));
        }
        if (lower.endsWith(".md")) {
            return Optional.of(normalizeName(fileName.substring(0, fileName.length() - 3)));
        }
        return Optional.empty();
    }

    public static String normalizeName(String name) {
        String trimmed = name.trim().toLowerCase(Locale.ROOT);
        if (trimmed.endsWith(".txt")) {
            trimmed = trimmed.substring(0, trimmed.length() - 4);
        } else if (trimmed.endsWith(".md")) {
            trimmed = trimmed.substring(0, trimmed.length() - 3);
        }
        return trimmed;
    }

    private void loadOne(
            Path path,
            String fileName,
            String name,
            Map<String, Personality> loaded,
            Set<String> refused,
            PersonalityLoadReport report,
            boolean firstRun,
            Map<String, String> pendingTrust
    ) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        String text = new String(bytes, StandardCharsets.UTF_8);
        String hash = TrustedManifest.sha256(bytes);

        if (guard != null) {
            ScanResult scan = guard.scan(text, ScanMode.PERSONA, fileName);
            logFindings(scan.findings());
            if (scan.blocked()) {
                refused.add(name);
                report.status(new PersonaStatus(name, fileName, "blocked", firstFinding(scan)));
                report.alert("Personality " + fileName + " was refused by prompt validation.");
                logger.warning("Personality " + fileName + " was refused by prompt validation.");
                return;
            }
            text = scan.text();
        }

        if (manifest != null && settings.integrityEnabled() && !firstRun) {
            Optional<String> trusted = manifest.hashOf(fileName);
            if (trusted.isEmpty()) {
                refused.add(name);
                report.status(new PersonaStatus(name, fileName, "untrusted", "run /cit2ai persona trust " + name));
                report.alert("Personality " + fileName + " is not in the trust manifest.");
                logger.warning("Personality " + fileName + " is not trusted. Use /cit2ai persona trust " + name + ".");
                return;
            }
            if (!trusted.get().equalsIgnoreCase(hash)) {
                String detail = "hash changed from " + shortHash(trusted.get()) + " to " + shortHash(hash);
                if (settings.integrityMismatchAction() == PromptGuardSettings.IntegrityMismatchAction.BLOCK) {
                    refused.add(name);
                    report.status(new PersonaStatus(name, fileName, "mismatch", detail));
                    report.alert("Personality " + fileName + " does not match its trusted hash.");
                    logger.warning("Personality " + fileName + " does not match its trusted hash. " + detail);
                    return;
                }
                report.status(new PersonaStatus(name, fileName, "mismatch-warn", detail));
                report.alert("Personality " + fileName + " changed since it was trusted.");
                logger.warning("Personality " + fileName + " changed since it was trusted. Loading anyway because mismatch-action is warn.");
            } else {
                report.status(new PersonaStatus(name, fileName, "trusted", shortHash(hash)));
            }
        } else if (firstRun) {
            pendingTrust.put(fileName, hash);
            report.status(new PersonaStatus(name, fileName, "auto-trusted", shortHash(hash)));
        } else {
            report.status(new PersonaStatus(name, fileName, "loaded", ""));
        }

        PersonalityFrontMatter.Parsed parsed;
        try {
            parsed = PersonalityFrontMatter.parse(text);
        } catch (RuntimeException ex) {
            parsed = new PersonalityFrontMatter.Parsed(text, DelayMessageSet.empty());
        }
        DelayMessageSet delayMessages = parsed.delayMessages();
        if (guard != null) {
            delayMessages = sanitizeDelayMessages(delayMessages, fileName);
        }
        loaded.put(name, new Personality(name, fileName, parsed.body(), delayMessages));
    }

    private DelayMessageSet sanitizeDelayMessages(DelayMessageSet messages, String fileName) {
        return new DelayMessageSet(
                sanitizeDelayLines(messages.considering(), fileName + "#considering"),
                sanitizeDelayLines(messages.thinking(), fileName + "#thinking"),
                sanitizeDelayLines(messages.fallback(), fileName + "#fallback")
        );
    }

    private List<String> sanitizeDelayLines(List<String> lines, String source) {
        List<String> cleaned = new ArrayList<>();
        for (String line : lines) {
            String safe = guard.sanitizePlayerFacing(line, source);
            if (!safe.isBlank()) {
                cleaned.add(safe);
            }
        }
        return cleaned;
    }

    private void logFindings(List<PromptFinding> findings) {
        for (PromptFinding finding : findings) {
            String line = "Prompt guard " + finding.describe();
            if (finding.action() == PromptAction.BLOCK) {
                logger.warning(line);
            } else {
                logger.info(line);
            }
        }
    }

    static String shortHash(String hash) {
        if (hash == null || hash.isBlank()) {
            return "";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12);
    }

    private static String firstFinding(ScanResult scan) {
        if (scan.findings().isEmpty()) {
            return "";
        }
        return scan.findings().getFirst().describe();
    }
}
