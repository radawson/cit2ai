package net.cit2ai.safety;

/**
 * How a piece of text will be used. Persona files can be refused. Player chat
 * and player-facing lines are stripped so a conversation can continue.
 */
public enum ScanMode {
    PERSONA,
    PLAYER,
    OUTPUT,
    PLAYER_FACING
}
