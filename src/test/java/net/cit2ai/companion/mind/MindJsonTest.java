package net.cit2ai.companion.mind;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MindJsonTest {
    @Test
    void extractParserReadsMemoriesAndIgnoresBlankRows() {
        List<MindJson.ExtractedMemory> memories = MindJson.parseExtract("""
                ```json
                {"memories":[{"text":"Likes river stones","importance":8,"kind":"preference"},{"text":""}]}
                ```
                """);
        assertEquals(1, memories.size());
        assertEquals("Likes river stones", memories.getFirst().text());
        assertEquals(8.0, memories.getFirst().importance(), 0.0001);
    }

    @Test
    void reflectionParserReadsValidatedFieldsAndRejectsGarbage() {
        MindJson.Reflection parsed = MindJson.parseReflection("""
                {"relationship":{"summary":"Travel partners","tone":"warm","trust":0.7,"affinity":0.8},
                 "traits":{"warmth":0.02,"boldness":-0.01},
                 "memories":{"drop":[4],"merge":[{"ids":[1,2],"text":"Shared the ridge watch","importance":6}]}}
                """);
        assertTrue(parsed.usable());
        assertEquals("Travel partners", parsed.summary());
        assertEquals(0.02, parsed.traitDeltas().get("warmth"), 0.0001);
        assertEquals(List.of(4L), parsed.dropIds());
        assertEquals(1, parsed.merges().size());
        assertFalse(MindJson.parseReflection("not json").usable());
    }
}
