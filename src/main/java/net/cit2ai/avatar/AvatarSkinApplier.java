package net.cit2ai.avatar;

import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.Trait;

import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies avatar skins through Citizens SkinTrait. Default-skin fetching stays
 * off so renaming the NPC never pulls a Mojang skin for the new name.
 */
public final class AvatarSkinApplier {
    private static final String SKIN_TRAIT = "net.citizensnpcs.trait.SkinTrait";

    private AvatarSkinApplier() {
    }

    public static void apply(NPC npc, AvatarSkin skin, Logger logger) {
        if (npc == null) {
            return;
        }
        AvatarSkin chosen = skin == null ? AvatarSkin.defaults() : skin;
        try {
            Trait trait = skinTrait(npc);
            if (trait == null) {
                return;
            }
            invoke(trait, "setFetchDefaultSkin", new Class<?>[]{boolean.class}, false);
            invoke(trait, "setShouldUpdateSkins", new Class<?>[]{boolean.class}, false);
            String currentTexture = stringValue(trait, "getTexture");
            String currentSignature = stringValue(trait, "getSignature");
            switch (chosen.kind()) {
                case PLAYER -> {
                    if (chosen.hasCachedTexture()) {
                        if (!chosen.texture().equals(currentTexture) || !chosen.signature().equals(currentSignature)) {
                            invoke(trait, "setSkinPersistent", new Class<?>[]{String.class, String.class, String.class},
                                    chosen.playerName(), chosen.signature(), chosen.texture());
                        }
                    } else if (currentTexture != null && !currentTexture.isBlank()) {
                        invoke(trait, "clearTexture", new Class<?>[]{});
                    }
                }
                case TEXTURE -> {
                    if (!chosen.texture().equals(currentTexture) || !chosen.signature().equals(currentSignature)) {
                        invoke(trait, "setSkinPersistent", new Class<?>[]{String.class, String.class, String.class},
                                "cit2ai-avatar", chosen.signature(), chosen.texture());
                    }
                }
                case DEFAULT -> {
                    if (currentTexture != null && !currentTexture.isBlank()) {
                        invoke(trait, "clearTexture", new Class<?>[]{});
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            if (logger != null) {
                logger.log(Level.WARNING, "Unable to apply avatar skin", ex);
            }
        }
    }

    private static Trait skinTrait(NPC npc) throws ClassNotFoundException {
        Class<? extends Trait> type = Class.forName(SKIN_TRAIT).asSubclass(Trait.class);
        return npc.getOrAddTrait(type);
    }

    private static void invoke(Trait trait, String method, Class<?>[] types, Object... args)
            throws ReflectiveOperationException {
        Method target = trait.getClass().getMethod(method, types);
        target.invoke(trait, args);
    }

    private static String stringValue(Trait trait, String method) throws ReflectiveOperationException {
        Object value = trait.getClass().getMethod(method).invoke(trait);
        return value == null ? "" : String.valueOf(value);
    }
}
