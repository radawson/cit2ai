package net.cit2ai.personality;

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

import net.cit2ai.conversation.DelayMessageSet;

/**
 * Loads reusable personality text from plugins/cit2ai/personalities.
 * File names without the .txt or .md extension are the personality ids.
 */
public final class PersonalityLibrary {
    private final Path folder;
    private volatile Map<String, Personality> personalities = Map.of();

    public PersonalityLibrary(Path folder) {
        this.folder = folder;
    }

    public Path folder() {
        return folder;
    }

    public synchronized void reload() {
        try {
            Files.createDirectories(folder);
            Map<String, Personality> loaded = new LinkedHashMap<>();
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
                    String text = Files.readString(path, StandardCharsets.UTF_8);
                    PersonalityFrontMatter.Parsed parsed;
                    try {
                        parsed = PersonalityFrontMatter.parse(text);
                    } catch (RuntimeException ex) {
                        parsed = new PersonalityFrontMatter.Parsed(text, DelayMessageSet.empty());
                    }
                    loaded.put(name.get(), new Personality(name.get(), fileName, parsed.body(), parsed.delayMessages()));
                }
            }
            this.personalities = Collections.unmodifiableMap(loaded);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to load personality files from " + folder, ex);
        }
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
}
