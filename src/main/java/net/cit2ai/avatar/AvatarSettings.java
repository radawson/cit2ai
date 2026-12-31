package net.cit2ai.avatar;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.Locale;

public final class AvatarSettings {
    private final String defaultName;
    private final String defaultWorld;
    private final int chunkTicketRadius;
    private final int idleSeconds;
    private final int moveTimeoutSeconds;
    private final double walkSpeed;
    private final double flySpeed;
    private final double arriveDistance;
    private final int followRefreshTicks;
    private final double sayRadius;
    private final boolean persist;
    private final boolean restoreOnEnable;
    private final boolean keepLoaded;
    private final AvatarSkin skin;
    private final double askRadius;
    private final int cameraWidth;
    private final int cameraHeight;
    private final double cameraFov;
    private final double cameraMaxDistance;
    private final double cameraFogStart;
    private final String snapshotFolder;
    private final int snapshotKeepCount;
    private final int snapshotKeepHours;
    private final String textureMode;
    private final String vanillaJar;
    private final String blueMapBaseUrl;
    private final String blueMapMap;
    private final boolean restEnabled;
    private final String restBind;
    private final int restPort;
    private final String restToken;

    public AvatarSettings(
            String defaultName,
            String defaultWorld,
            int chunkTicketRadius,
            int idleSeconds,
            int moveTimeoutSeconds,
            double walkSpeed,
            double flySpeed,
            double arriveDistance,
            int followRefreshTicks,
            double sayRadius,
            boolean persist,
            boolean restoreOnEnable,
            boolean keepLoaded,
            AvatarSkin skin,
            double askRadius,
            int cameraWidth,
            int cameraHeight,
            double cameraFov,
            double cameraMaxDistance,
            double cameraFogStart,
            String snapshotFolder,
            int snapshotKeepCount,
            int snapshotKeepHours,
            String textureMode,
            String vanillaJar,
            String blueMapBaseUrl,
            String blueMapMap,
            boolean restEnabled,
            String restBind,
            int restPort,
            String restToken
    ) {
        this.defaultName = blankTo(defaultName, "Guide");
        this.defaultWorld = defaultWorld == null ? "" : defaultWorld.trim();
        this.chunkTicketRadius = Math.max(1, Math.min(12, chunkTicketRadius));
        this.idleSeconds = Math.max(5, idleSeconds);
        this.moveTimeoutSeconds = Math.max(5, moveTimeoutSeconds);
        this.walkSpeed = walkSpeed <= 0 ? 1.0 : walkSpeed;
        this.flySpeed = flySpeed <= 0 ? 1.15 : flySpeed;
        this.arriveDistance = arriveDistance <= 0 ? 1.6 : arriveDistance;
        this.followRefreshTicks = Math.max(5, followRefreshTicks);
        this.sayRadius = sayRadius <= 0 ? 32.0 : sayRadius;
        this.persist = persist;
        this.restoreOnEnable = restoreOnEnable;
        this.keepLoaded = keepLoaded;
        this.skin = skin == null ? AvatarSkin.defaults() : skin;
        this.askRadius = askRadius <= 0 ? 32.0 : askRadius;
        this.cameraWidth = clamp(cameraWidth, 160, 3840, 1280);
        this.cameraHeight = clamp(cameraHeight, 90, 2160, 720);
        this.cameraFov = cameraFov <= 1 ? 70.0 : Math.min(120.0, cameraFov);
        this.cameraMaxDistance = cameraMaxDistance <= 8 ? 128.0 : Math.min(512.0, cameraMaxDistance);
        this.cameraFogStart = cameraFogStart <= 0 ? this.cameraMaxDistance * 0.55 : cameraFogStart;
        this.snapshotFolder = blankTo(snapshotFolder, "snapshots");
        this.snapshotKeepCount = Math.max(1, snapshotKeepCount);
        this.snapshotKeepHours = Math.max(1, snapshotKeepHours);
        this.textureMode = normalizeTextureMode(textureMode);
        this.vanillaJar = vanillaJar == null ? "" : vanillaJar.trim();
        this.blueMapBaseUrl = trimSlash(blueMapBaseUrl);
        this.blueMapMap = blueMapMap == null ? "" : blueMapMap.trim();
        this.restEnabled = restEnabled;
        this.restBind = blankTo(restBind, "127.0.0.1");
        this.restPort = restPort <= 0 ? 8765 : restPort;
        this.restToken = restToken == null ? "" : restToken;
    }

    public static AvatarSettings from(FileConfiguration config) {
        return new AvatarSettings(
                config.getString("avatar.name", "Guide"),
                config.getString("avatar.default-world", ""),
                config.getInt("avatar.chunk-ticket-radius", 4),
                config.getInt("avatar.idle-seconds", 45),
                config.getInt("avatar.move-timeout-seconds", 120),
                config.getDouble("avatar.walk-speed", 1.0),
                config.getDouble("avatar.fly-speed", 1.15),
                config.getDouble("avatar.arrive-distance", 1.6),
                config.getInt("avatar.follow-refresh-ticks", 10),
                config.getDouble("avatar.say-radius", 32.0),
                config.getBoolean("avatar.persist", true),
                config.getBoolean("avatar.restore-on-enable", true),
                config.getBoolean("avatar.keep-loaded", true),
                AvatarSkin.parse(config.get("avatar.skin", "none")),
                config.getDouble("avatar.ask-radius", 32.0),
                config.getInt("camera.width", 1280),
                config.getInt("camera.height", 720),
                config.getDouble("camera.fov", 70.0),
                config.getDouble("camera.max-distance", 128.0),
                config.getDouble("camera.fog-start", 70.0),
                config.getString("camera.output-folder", "snapshots"),
                config.getInt("camera.keep-count", 40),
                config.getInt("camera.keep-hours", 48),
                config.getString("camera.textures", "auto"),
                config.getString("camera.vanilla-jar", ""),
                config.getString("camera.bluemap.base-url", ""),
                config.getString("camera.bluemap.map", ""),
                config.getBoolean("avatar.rest.enabled", false),
                config.getString("avatar.rest.bind", "127.0.0.1"),
                config.getInt("avatar.rest.port", 8765),
                config.getString("avatar.rest.token", "")
        );
    }

    public static AvatarSettings defaults() {
        return from(new org.bukkit.configuration.file.YamlConfiguration());
    }

    public boolean restBindIsLoopback() {
        String bind = restBind.toLowerCase(Locale.ROOT);
        return bind.equals("127.0.0.1") || bind.equals("localhost") || bind.equals("::1");
    }

    public boolean texturesEnabled() {
        return !"off".equals(textureMode);
    }

    public boolean texturesRequired() {
        return "on".equals(textureMode);
    }

    private static String normalizeTextureMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "auto";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.equals("on") || value.equals("true") || value.equals("yes")) {
            return "on";
        }
        if (value.equals("off") || value.equals("false") || value.equals("no")) {
            return "off";
        }
        return "auto";
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static int clamp(int value, int min, int max, int fallback) {
        if (value <= 0) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    public String defaultName() { return defaultName; }
    public String defaultWorld() { return defaultWorld; }
    public int chunkTicketRadius() { return chunkTicketRadius; }
    public int idleSeconds() { return idleSeconds; }
    public int moveTimeoutSeconds() { return moveTimeoutSeconds; }
    public double walkSpeed() { return walkSpeed; }
    public double flySpeed() { return flySpeed; }
    public double arriveDistance() { return arriveDistance; }
    public int followRefreshTicks() { return followRefreshTicks; }
    public double sayRadius() { return sayRadius; }
    public boolean persist() { return persist; }
    public boolean restoreOnEnable() { return restoreOnEnable; }
    public boolean keepLoaded() { return keepLoaded; }
    public AvatarSkin skin() { return skin; }
    public double askRadius() { return askRadius; }
    public int cameraWidth() { return cameraWidth; }
    public int cameraHeight() { return cameraHeight; }
    public double cameraFov() { return cameraFov; }
    public double cameraMaxDistance() { return cameraMaxDistance; }
    public double cameraFogStart() { return cameraFogStart; }
    public String snapshotFolder() { return snapshotFolder; }
    public int snapshotKeepCount() { return snapshotKeepCount; }
    public int snapshotKeepHours() { return snapshotKeepHours; }
    public String textureMode() { return textureMode; }
    public String vanillaJar() { return vanillaJar; }
    public String blueMapBaseUrl() { return blueMapBaseUrl; }
    public String blueMapMap() { return blueMapMap; }
    public boolean restEnabled() { return restEnabled; }
    public String restBind() { return restBind; }
    public int restPort() { return restPort; }
    public String restToken() { return restToken; }
}
