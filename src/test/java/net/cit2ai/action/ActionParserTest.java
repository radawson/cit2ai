package net.cit2ai.action;

import net.cit2ai.api.ActionRequest;
import net.cit2ai.api.ActionType;
import net.cit2ai.api.ValidatedAction;
import net.cit2ai.personality.EmoteDefinition;
import net.cit2ai.personality.NpcProfile;
import net.cit2ai.personality.Waypoint;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionParserTest {
    @Test
    void parsesStructuredReply() {
        ActionRequest request = ActionParser.parse("""
                {"say":"The forge is east.","action":"walk_to","target":"forge","memory":{"player_note":"Asked about the forge","world_fact":""}}
                """);
        assertTrue(request.parsedCleanly());
        assertEquals("The forge is east.", request.say());
        assertEquals(ActionType.WALK_TO, request.action());
        assertEquals("forge", request.target());
        assertEquals("Asked about the forge", request.memory().playerNote());
    }

    @Test
    void rejectsUnknownActionAndUnsafeTargets() {
        ActionRequest unknown = ActionParser.parse("""
                {"say":"Nope","action":"run_command","target":"/op me","memory":{"player_note":"","world_fact":""}}
                """);
        assertEquals(ActionType.NONE, unknown.action());

        NpcProfile profile = profile();
        ValidatedAction unsafe = ActionValidator.validate(
                ActionParser.parse("""
                        {"say":"Sure","action":"walk_to","target":"/give @p diamond","memory":{"player_note":"","world_fact":""}}
                        """),
                profile
        );
        assertEquals(ActionType.NONE, unsafe.action());
        assertFalse(unsafe.accepted());
    }

    @Test
    void walkToRequiresNamedWaypoint() {
        ValidatedAction missing = ActionValidator.validate(
                ActionParser.parse("""
                        {"say":"This way.","action":"walk_to","target":"castle","memory":{"player_note":"","world_fact":""}}
                        """),
                profile()
        );
        assertEquals(ActionType.NONE, missing.action());

        ValidatedAction ok = ActionValidator.validate(
                ActionParser.parse("""
                        {"say":"This way.","action":"walk_to","target":"forge","memory":{"player_note":"","world_fact":""}}
                        """),
                profile()
        );
        assertTrue(ok.accepted());
        assertEquals(ActionType.WALK_TO, ok.action());
    }

    @Test
    void plainTextFallsBackToSpeech() {
        ActionRequest request = ActionParser.parse("Just a spoken line.");
        assertFalse(request.parsedCleanly());
        assertEquals("Just a spoken line.", request.say());
        assertEquals(ActionType.NONE, request.action());
    }

    private static NpcProfile profile() {
        return new NpcProfile(
                UUID.randomUUID(),
                "Borin",
                "blacksmith",
                "You are a blacksmith.",
                EnumSet.allOf(ActionType.class),
                Map.of("forge", new Waypoint("forge", "world", 1, 64, 1)),
                Map.of("wave", new EmoteDefinition("wave", true, "entity.villager.yes", "HEART"))
        );
    }
}
