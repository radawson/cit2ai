package net.cit2ai.avatar;

import net.cit2ai.Cit2AiPlugin;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.entity.Player;

import java.util.Map;

final class AvatarInventoryHost implements InventoryHost {
    private final Cit2AiPlugin plugin;

    AvatarInventoryHost(Cit2AiPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public NPC npc() {
        return plugin.avatar() == null ? null : plugin.avatar().npc();
    }

    @Override
    public String displayName() {
        NPC npc = npc();
        if (npc != null && npc.getName() != null && !npc.getName().isBlank()) {
            return npc.getName();
        }
        return plugin.avatarSettings() == null ? "Guide" : plugin.avatarSettings().defaultName();
    }

    @Override
    public String noun() {
        return "avatar";
    }

    @Override
    public boolean privilegedHolder(Player player) {
        return plugin.avatar() != null
                && plugin.avatar().companionActive()
                && player != null
                && player.getName().equalsIgnoreCase(plugin.avatar().companionPlayerName());
    }

    @Override
    public void speak(Player player, String message) {
        String line = displayName() + ": " + message;
        if (player != null && player.isOnline()) {
            player.sendMessage(line);
        }
    }

    @Override
    public void publish(String type, Map<String, String> data) {
        if (plugin.avatar() != null) {
            plugin.avatar().events().publish(type, data);
        }
    }

    @Override
    public void onUnhandledChat(Player player, String text, String rawMessage) {
        if (plugin.avatar() != null) {
            plugin.avatar().publishAddressedChat(player, text, rawMessage);
        }
    }
}
