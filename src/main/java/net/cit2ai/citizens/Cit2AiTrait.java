package net.cit2ai.citizens;

import net.cit2ai.Cit2AiPlugin;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.persistence.Persist;
import net.citizensnpcs.api.trait.Trait;
import net.citizensnpcs.api.trait.TraitName;
import org.bukkit.event.EventHandler;
import org.bukkit.plugin.java.JavaPlugin;

@TraitName("cit2ai")
public final class Cit2AiTrait extends Trait {
    @Persist("personality")
    private String personality = "";

    public Cit2AiTrait() {
        super("cit2ai");
    }

    public String personality() {
        return personality == null ? "" : personality;
    }

    public void setPersonality(String personality) {
        this.personality = personality == null ? "" : personality;
    }

    @EventHandler
    public void onRightClick(NPCRightClickEvent event) {
        if (event.getNPC() != getNPC()) {
            return;
        }
        Cit2AiPlugin plugin = JavaPlugin.getPlugin(Cit2AiPlugin.class);
        plugin.warmupIfConfigured();
        plugin.conversations().startFromClick(event.getClicker(), getNPC());
    }

    @Override
    public void onRemove() {
        Cit2AiPlugin plugin = JavaPlugin.getPlugin(Cit2AiPlugin.class);
        if (npc != null) {
            plugin.conversations().endSessionsForNpc(npc.getUniqueId());
        }
    }
}
