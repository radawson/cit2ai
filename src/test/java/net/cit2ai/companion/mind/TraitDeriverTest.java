package net.cit2ai.companion.mind;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraitDeriverTest {
    @Test
    void starterTraitsComeFromThePersonalityFileProse() throws Exception {
        String raw = Files.readString(Path.of("src/main/resources/personalities/companion.md"), StandardCharsets.UTF_8);
        List<TraitSpec> starter = TraitDeriver.starter(raw, CompanionMindSettings.defaultTraits(0.05, 0.95));
        TraitSet traits = TraitSet.seeded(starter, 0.04);
        assertTrue(traits.get("warmth") > 0.50);
        assertTrue(traits.get("formality") < 0.50);
        assertTrue(traits.get("curiosity") > 0.50);
    }

    @Test
    void frontMatterOverridesDerivedSeedsAndResetUsesTheCurrentFile() {
        String first = """
                ---
                traits:
                  warmth: 0.20
                  boldness: 0.80
                ---
                You are a quiet companion.
                """;
        String edited = """
                You are a warm, friendly, helpful companion. Speak warmly.
                """;
        List<TraitSpec> specs = CompanionMindSettings.defaultTraits(0.05, 0.95);
        assertEquals(0.20, TraitSet.seeded(TraitDeriver.starter(first, specs), 0.04).get("warmth"), 0.0001);
        assertTrue(TraitSet.seeded(TraitDeriver.starter(edited, specs), 0.04).get("warmth") > 0.50);
    }

    @Test
    void partialFrontMatterKeepsProseDerivedTraits() {
        String raw = """
                ---
                traits:
                  boldness: 0.80
                ---
                You are a warm, friendly, helpful companion.
                """;
        List<TraitSpec> specs = CompanionMindSettings.defaultTraits(0.05, 0.95);
        TraitSet traits = TraitSet.seeded(TraitDeriver.starter(raw, specs), 0.04);
        assertEquals(0.80, traits.get("boldness"), 0.0001);
        assertTrue(traits.get("warmth") > 0.50);
    }
}
