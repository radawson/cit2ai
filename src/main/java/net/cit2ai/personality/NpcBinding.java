package net.cit2ai.personality;

import net.cit2ai.api.ActionType;
import net.cit2ai.conversation.DelayMessageSet;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-NPC settings kept separate from shared personality text files.
 */
public final class NpcBinding {
    private final UUID npcId;
    private String personality;
    private String displayName;
    private final Set<ActionType> allowedActions;
    private final Map<String, Waypoint> waypoints;
    private final Map<String, EmoteDefinition> emotes;
    private DelayMessageSet delayMessages;

    public NpcBinding(
            UUID npcId,
            String personality,
            String displayName,
            Set<ActionType> allowedActions,
            Map<String, Waypoint> waypoints,
            Map<String, EmoteDefinition> emotes
    ) {
        this(npcId, personality, displayName, allowedActions, waypoints, emotes, DelayMessageSet.empty());
    }

    public NpcBinding(
            UUID npcId,
            String personality,
            String displayName,
            Set<ActionType> allowedActions,
            Map<String, Waypoint> waypoints,
            Map<String, EmoteDefinition> emotes,
            DelayMessageSet delayMessages
    ) {
        this.npcId = npcId;
        this.personality = personality == null ? "" : PersonalityLibrary.normalizeName(personality);
        this.displayName = displayName == null ? "" : displayName;
        this.allowedActions = allowedActions == null || allowedActions.isEmpty()
                ? EnumSet.noneOf(ActionType.class)
                : EnumSet.copyOf(allowedActions);
        this.waypoints = new LinkedHashMap<>(waypoints == null ? Map.of() : waypoints);
        this.emotes = new LinkedHashMap<>(emotes == null ? Map.of() : emotes);
        this.delayMessages = delayMessages == null ? DelayMessageSet.empty() : delayMessages;
    }

    public static NpcBinding create(UUID npcId, String personality, String displayName) {
        return new NpcBinding(npcId, personality, displayName, EnumSet.noneOf(ActionType.class), Map.of(), Map.of());
    }

    public UUID npcId() { return npcId; }
    public String personality() { return personality; }
    public String displayName() { return displayName; }
    public Set<ActionType> allowedActions() { return allowedActions; }
    public Map<String, Waypoint> waypoints() { return waypoints; }
    public Map<String, EmoteDefinition> emotes() { return emotes; }
    public DelayMessageSet delayMessages() { return delayMessages; }

    public void setPersonality(String personality) {
        this.personality = personality == null ? "" : PersonalityLibrary.normalizeName(personality);
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName == null ? "" : displayName;
    }

    public void setDelayMessages(DelayMessageSet delayMessages) {
        this.delayMessages = delayMessages == null ? DelayMessageSet.empty() : delayMessages;
    }
}
