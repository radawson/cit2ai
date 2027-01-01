package net.cit2ai.avatar;

/**
 * Extension point for later optional abilities. Fight and carry stay off unless
 * both config and permission allow them. The current avatar never uses these
 * abilities; callers can query the gate before a later implementation lands.
 */
public final class AvatarAbilities {
    public static final String FIGHT_PERMISSION = "cit2ai.avatar.ability.fight";
    public static final String CARRY_PERMISSION = "cit2ai.avatar.ability.carry";

    private final AvatarCompanionSettings settings;

    public AvatarAbilities(AvatarCompanionSettings settings) {
        this.settings = settings;
    }

    public boolean fightAllowed(boolean hasPermission) {
        return settings.fightEnabled() && hasPermission;
    }

    public boolean carryAllowed(boolean hasPermission) {
        return settings.carryEnabled() && hasPermission;
    }

    public boolean fightEnabled() {
        return settings.fightEnabled();
    }

    public boolean carryEnabled() {
        return settings.carryEnabled();
    }

    public String describe() {
        return describe(false);
    }

    public String describe(boolean inventoryEnabled) {
        String inventory = inventoryEnabled ? "true" : "false";
        return "fight=" + settings.fightEnabled() + " carry=" + settings.carryEnabled()
                + " inventory=" + inventory + " give=" + inventory + " take=" + inventory
                + " equip=" + inventory
                + " (disabled abilities stay unused)";
    }
}
