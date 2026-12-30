package net.cit2ai.camera;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.logging.Logger;

/**
 * Optional block textures loaded from a vanilla or Paper jar. When textures are
 * missing, the raycaster falls back to {@link BlockAppearance} colors.
 */
public final class TextureAtlas implements AutoCloseable {
    private final JarFile jar;
    private final Map<String, BufferedImage> cache = new ConcurrentHashMap<>();
    private final boolean available;

    private TextureAtlas(JarFile jar) {
        this.jar = jar;
        this.available = jar != null;
    }

    public static TextureAtlas open(Path configuredJar, Path serverRoot, Logger logger) {
        Path jarPath = configuredJar;
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            jarPath = findVanillaJar(serverRoot);
        }
        if (jarPath == null) {
            if (logger != null) {
                logger.info("Camera textures: no vanilla jar found, using block colors.");
            }
            return new TextureAtlas(null);
        }
        try {
            JarFile jar = new JarFile(jarPath.toFile());
            if (jar.getJarEntry("assets/minecraft/textures/block/stone.png") == null) {
                jar.close();
                if (logger != null) {
                    logger.info("Camera textures: " + jarPath + " has no block textures, using block colors.");
                }
                return new TextureAtlas(null);
            }
            if (logger != null) {
                logger.info("Camera textures loaded from " + jarPath);
            }
            return new TextureAtlas(jar);
        } catch (IOException ex) {
            if (logger != null) {
                logger.warning("Camera textures: unable to open " + jarPath + ": " + ex.getMessage());
            }
            return new TextureAtlas(null);
        }
    }

    public static TextureAtlas empty() {
        return new TextureAtlas(null);
    }

    public boolean available() {
        return available;
    }

    public Integer sample(String textureName, double u, double v) {
        if (!available || textureName == null) {
            return null;
        }
        BufferedImage image = cache.computeIfAbsent(textureName.toLowerCase(Locale.ROOT), this::load);
        if (image == null || image == MISSING) {
            return null;
        }
        int width = image.getWidth();
        int height = Math.min(image.getHeight(), width);
        int x = Math.floorMod((int) Math.floor(u * width), width);
        int y = Math.floorMod((int) Math.floor(v * height), height);
        return image.getRGB(x, y);
    }

    private BufferedImage load(String textureName) {
        if (jar == null) {
            return null;
        }
        String path = "assets/minecraft/textures/block/" + textureName + ".png";
        JarEntry entry = jar.getJarEntry(path);
        if (entry == null) {
            return MISSING;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            BufferedImage image = ImageIO.read(in);
            return image == null ? MISSING : image;
        } catch (IOException ex) {
            return MISSING;
        }
    }

    static Path findVanillaJar(Path serverRoot) {
        if (serverRoot == null || !Files.isDirectory(serverRoot)) {
            return null;
        }
        Path cache = serverRoot.resolve("cache");
        Path found = firstJarWithStone(cache);
        if (found != null) {
            return found;
        }
        Path versions = serverRoot.resolve("versions");
        if (Files.isDirectory(versions)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(versions)) {
                for (Path versionDir : stream) {
                    found = firstJarWithStone(versionDir);
                    if (found != null) {
                        return found;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return firstJarWithStone(serverRoot);
    }

    private static Path firstJarWithStone(Path folder) {
        if (folder == null || !Files.isDirectory(folder)) {
            return null;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.jar")) {
            for (Path jar : stream) {
                if (containsStone(jar)) {
                    return jar;
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static boolean containsStone(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            return jar.getJarEntry("assets/minecraft/textures/block/stone.png") != null;
        } catch (IOException ex) {
            return false;
        }
    }

    @Override
    public void close() {
        if (jar != null) {
            try {
                jar.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static final BufferedImage MISSING = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
}
