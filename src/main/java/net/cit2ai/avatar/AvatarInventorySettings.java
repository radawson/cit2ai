package net.cit2ai.avatar;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;

public final class AvatarInventorySettings {
    private final boolean enabled;
    private final boolean sneakGivesStack;
    private final double giveRange;
    private final AvatarInventoryAccess.GiveScope giveScope;
    private final List<String> giveList;
    private final boolean gui;
    private final boolean llmIntent;

    public AvatarInventorySettings(
            boolean enabled,
            boolean sneakGivesStack,
            double giveRange,
            AvatarInventoryAccess.GiveScope giveScope,
            List<String> giveList,
            boolean gui,
            boolean llmIntent
    ) {
        this.enabled = enabled;
        this.sneakGivesStack = sneakGivesStack;
        this.giveRange = giveRange <= 0 ? 8.0 : giveRange;
        this.giveScope = giveScope == null ? AvatarInventoryAccess.GiveScope.ANYONE : giveScope;
        this.giveList = giveList == null ? List.of() : List.copyOf(giveList);
        this.gui = gui;
        this.llmIntent = llmIntent;
    }

    public static AvatarInventorySettings from(FileConfiguration config) {
        List<String> names = new ArrayList<>();
        if (config != null) {
            names.addAll(config.getStringList("avatar.inventory.give-list"));
        }
        return new AvatarInventorySettings(
                config == null || config.getBoolean("avatar.inventory.enabled", true),
                config == null || config.getBoolean("avatar.inventory.sneak-gives-stack", true),
                config == null ? 8.0 : config.getDouble("avatar.inventory.give-range", 8.0),
                AvatarInventoryAccess.parseGiveScope(
                        config == null ? "anyone" : config.getString("avatar.inventory.who-can-give", "anyone")
                ),
                names,
                config == null || config.getBoolean("avatar.inventory.gui", true),
                config == null || config.getBoolean("avatar.inventory.llm-intent", true)
        );
    }

    public static AvatarInventorySettings defaults() {
        return from(new org.bukkit.configuration.file.YamlConfiguration());
    }

    public boolean enabled() { return enabled; }
    public boolean sneakGivesStack() { return sneakGivesStack; }
    public double giveRange() { return giveRange; }
    public AvatarInventoryAccess.GiveScope giveScope() { return giveScope; }
    public List<String> giveList() { return giveList; }
    public boolean gui() { return gui; }
    public boolean llmIntent() { return llmIntent; }

    public boolean giveWholeStack(boolean sneaking) {
        return sneakGivesStack == sneaking;
    }
}
