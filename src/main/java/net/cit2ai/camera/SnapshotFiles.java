package net.cit2ai.camera;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class SnapshotFiles {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private SnapshotFiles() {
    }

    public record Written(Path png, Path metadata, String fileName) {
    }

    public static Written write(
            Path folder,
            BufferedImage image,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            String blueMap,
            boolean textured
    ) throws IOException {
        Files.createDirectories(folder);
        Instant now = Instant.now();
        String stamp = STAMP.format(now);
        String base = sanitize(world)
                + "_" + coord(x)
                + "_" + coord(y)
                + "_" + coord(z)
                + "_" + stamp;
        Path png = folder.resolve(base + ".png");
        Path json = folder.resolve(base + ".json");
        ImageIO.write(image, "png", png.toFile());
        JsonObject meta = new JsonObject();
        meta.addProperty("world", world);
        meta.addProperty("x", x);
        meta.addProperty("y", y);
        meta.addProperty("z", z);
        meta.addProperty("yaw", yaw);
        meta.addProperty("pitch", pitch);
        meta.addProperty("width", image.getWidth());
        meta.addProperty("height", image.getHeight());
        meta.addProperty("capturedAt", now.toString());
        meta.addProperty("file", png.getFileName().toString());
        meta.addProperty("bluemap", blueMap);
        meta.addProperty("textured", textured);
        Files.writeString(json, GSON.toJson(meta), StandardCharsets.UTF_8);
        return new Written(png, json, png.getFileName().toString());
    }

    public static void cleanup(Path folder, int keepCount, int keepHours) throws IOException {
        if (!Files.isDirectory(folder)) {
            return;
        }
        List<Path> pngs = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.png")) {
            for (Path path : stream) {
                pngs.add(path);
            }
        }
        pngs.sort(Comparator.comparingLong((Path path) -> path.toFile().lastModified()).reversed());
        long cutoff = System.currentTimeMillis() - keepHours * 3_600_000L;
        for (int i = 0; i < pngs.size(); i++) {
            Path png = pngs.get(i);
            boolean tooMany = i >= keepCount;
            boolean tooOld = png.toFile().lastModified() < cutoff;
            if (tooMany || tooOld) {
                Files.deleteIfExists(png);
                String name = png.getFileName().toString();
                Files.deleteIfExists(folder.resolve(name.substring(0, name.length() - 4) + ".json"));
            }
        }
    }

    public static Path resolveSafe(Path folder, String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            return null;
        }
        Path resolved = folder.resolve(fileName).normalize();
        if (!resolved.startsWith(folder.normalize())) {
            return null;
        }
        return resolved;
    }

    private static String sanitize(String world) {
        if (world == null || world.isBlank()) {
            return "world";
        }
        return world.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String coord(double value) {
        return String.format(Locale.ROOT, "%.1f", value).replace('-', 'm').replace('.', '_');
    }
}
