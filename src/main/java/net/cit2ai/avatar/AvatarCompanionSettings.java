package net.cit2ai.avatar;

import org.bukkit.configuration.file.FileConfiguration;

public final class AvatarCompanionSettings {
    private final double spacing;
    private final double catchUpDistance;
    private final int hostileScanTicks;
    private final double hostileRadius;
    private final int eventBuffer;
    private final int locationEventTicks;
    private final boolean fightEnabled;
    private final boolean carryEnabled;

    public AvatarCompanionSettings(
            double spacing,
            double catchUpDistance,
            int hostileScanTicks,
            double hostileRadius,
            int eventBuffer,
            int locationEventTicks,
            boolean fightEnabled,
            boolean carryEnabled
    ) {
        this.spacing = spacing <= 0.8 ? 3.0 : spacing;
        this.catchUpDistance = catchUpDistance <= this.spacing ? 18.0 : catchUpDistance;
        this.hostileScanTicks = Math.max(20, hostileScanTicks);
        this.hostileRadius = hostileRadius <= 4 ? 16.0 : hostileRadius;
        this.eventBuffer = Math.max(16, eventBuffer);
        this.locationEventTicks = Math.max(10, locationEventTicks);
        this.fightEnabled = fightEnabled;
        this.carryEnabled = carryEnabled;
    }

    public static AvatarCompanionSettings from(FileConfiguration config) {
        return new AvatarCompanionSettings(
                config.getDouble("avatar.companion.spacing", 3.0),
                config.getDouble("avatar.companion.catch-up-distance", 18.0),
                config.getInt("avatar.companion.hostile-scan-ticks", 40),
                config.getDouble("avatar.companion.hostile-radius", 16.0),
                config.getInt("avatar.companion.event-buffer", 128),
                config.getInt("avatar.companion.location-event-ticks", 20),
                config.getBoolean("avatar.abilities.fight", false),
                config.getBoolean("avatar.abilities.carry", false)
        );
    }

    public double spacing() { return spacing; }
    public double catchUpDistance() { return catchUpDistance; }
    public int hostileScanTicks() { return hostileScanTicks; }
    public double hostileRadius() { return hostileRadius; }
    public int eventBuffer() { return eventBuffer; }
    public int locationEventTicks() { return locationEventTicks; }
    public boolean fightEnabled() { return fightEnabled; }
    public boolean carryEnabled() { return carryEnabled; }
}
