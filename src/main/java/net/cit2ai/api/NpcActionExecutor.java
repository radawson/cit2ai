package net.cit2ai.api;

import java.util.UUID;

/**
 * Executes a validated NPC action. Implementations must run Bukkit work on the main thread
 * and re-check that the player and NPC are still valid and nearby.
 */
public interface NpcActionExecutor {
    void execute(UUID npcId, UUID playerId, ValidatedAction action);
}
