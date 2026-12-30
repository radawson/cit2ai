package net.cit2ai.citizens;

import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.trait.Trait;
import net.citizensnpcs.api.trait.TraitName;
import org.bukkit.event.EventHandler;

@TraitName("cit2aiavatar")
public final class AvatarTrait extends Trait {
    public AvatarTrait() {
        super("cit2aiavatar");
    }

    @EventHandler
    public void onRightClick(NPCRightClickEvent event) {
        if (event.getNPC() != getNPC()) {
            return;
        }
        event.setCancelled(true);
    }
}
