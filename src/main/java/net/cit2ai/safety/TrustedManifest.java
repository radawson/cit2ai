package net.cit2ai.safety;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Operator-approved SHA-256 hashes for personality files.
 */
public final class TrustedManifest {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<ManifestFile>() { }.getType();

    private final Path path;
    private Map<String, String> hashes = new LinkedHashMap<>();
    private boolean initialized;
    private boolean corrupt;
    private boolean missingAfterInit;

    public TrustedManifest(Path path) {
        this.path = path;
    }

    public Path path() {
        return path;
    }

    public Path markerPath() {
        return path.resolveSibling(".trust-initialized");
    }

    public synchronized void load() {
        hashes = new LinkedHashMap<>();
        initialized = false;
        corrupt = false;
        missingAfterInit = false;
        boolean marker = Files.isRegularFile(markerPath());
        if (!Files.isRegularFile(path)) {
            if (marker) {
                initialized = true;
                missingAfterInit = true;
            }
            return;
        }
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            ManifestFile parsed = GSON.fromJson(json, MAP_TYPE);
            if (parsed != null && parsed.files != null) {
                hashes.putAll(parsed.files);
            }
            initialized = parsed != null && parsed.initialized;
            if (!hashes.isEmpty()) {
                initialized = true;
            }
            if (!marker) {
                writeMarker();
            }
        } catch (IOException | RuntimeException ex) {
            hashes = new LinkedHashMap<>();
            initialized = true;
            corrupt = true;
        }
    }

    public synchronized boolean exists() {
        return Files.isRegularFile(path);
    }

    public synchronized boolean initialized() {
        return initialized;
    }

    public synchronized boolean corrupt() {
        return corrupt;
    }

    public synchronized boolean missingAfterInit() {
        return missingAfterInit;
    }

    public synchronized boolean needsFirstRunTrust() {
        return !exists() && !Files.isRegularFile(markerPath()) && !corrupt && !missingAfterInit;
    }

    public synchronized Optional<String> hashOf(String fileName) {
        return Optional.ofNullable(hashes.get(fileName));
    }

    public synchronized Map<String, String> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(hashes));
    }

    public synchronized void put(String fileName, String sha256) {
        hashes.put(fileName, sha256);
        initialized = true;
    }

    public synchronized void remove(String fileName) {
        hashes.remove(fileName);
    }

    public synchronized void save() {
        try {
            Files.createDirectories(path.getParent());
            ManifestFile file = new ManifestFile();
            file.version = 1;
            file.initialized = true;
            file.files = new LinkedHashMap<>(hashes);
            Files.writeString(path, GSON.toJson(file), StandardCharsets.UTF_8);
            writeMarker();
            initialized = true;
            corrupt = false;
            missingAfterInit = false;
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to write personality trust manifest " + path, ex);
        }
    }

    private void writeMarker() throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(markerPath(), "initialized\n", StandardCharsets.UTF_8);
    }

    public static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes == null ? new byte[0] : bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required", ex);
        }
    }

    public static String sha256(Path file) throws IOException {
        return sha256(Files.readAllBytes(file));
    }

    private static final class ManifestFile {
        int version = 1;
        boolean initialized;
        Map<String, String> files = new LinkedHashMap<>();
    }
}
