package net.cit2ai.avatar;

import net.citizensnpcs.api.npc.NPC;
import org.bukkit.entity.Player;

import java.util.Map;

/**
 * Live NPC and speech hooks for a stored inventory. The assistant avatar and
 * each AI companion share {@link AvatarInventoryService} through this host.
 */
public interface InventoryHost {
    NPC npc();

    String displayName();

    String noun();

    boolean privilegedHolder(Player player);

    void speak(Player player, String message);

    void publish(String type, Map<String, String> data);

    void onUnhandledChat(Player player, String text, String rawMessage);
}
