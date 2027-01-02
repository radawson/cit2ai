package net.cit2ai.storage;

public final class TableNames {
    private final String prefix;

    public TableNames(String prefix) {
        this.prefix = DatabaseSettings.sanitizePrefix(prefix);
    }

    public String prefix() {
        return prefix;
    }

    public String meta() { return prefix + "meta"; }
    public String npcBindings() { return prefix + "npc_bindings"; }
    public String npcWaypoints() { return prefix + "npc_waypoints"; }
    public String npcEmotes() { return prefix + "npc_emotes"; }
    public String npcDelayMessages() { return prefix + "npc_delay_messages"; }
    public String conversationTurns() { return prefix + "conversation_turns"; }
    public String playerMemories() { return prefix + "player_memories"; }
    public String worldFacts() { return prefix + "world_facts"; }
    public String relationshipNotes() { return prefix + "relationship_notes"; }
    public String conversationSummaries() { return prefix + "conversation_summaries"; }
    public String avatarState() { return prefix + "avatar_state"; }
    public String avatarInventory() { return prefix + "avatar_inventory"; }
    public String companionState() { return prefix + "companion_state"; }
    public String companionInventory() { return prefix + "companion_inventory"; }
    public String companionTurns() { return prefix + "companion_turns"; }
    public String companionEpisodes() { return prefix + "companion_episodes"; }
    public String companionRelationships() { return prefix + "companion_relationships"; }
    public String companionPersonality() { return prefix + "companion_personality"; }
    public String companionMindJobs() { return prefix + "companion_mind_jobs"; }
}
