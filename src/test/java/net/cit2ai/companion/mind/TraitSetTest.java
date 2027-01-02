package net.cit2ai.companion.mind;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraitSetTest {
    @Test
    void deltasAreClampedToMaxStepAndBounds() {
        List<TraitSpec> specs = List.of(
                new TraitSpec("warmth", 0.70, 0.20, 0.80),
                new TraitSpec("boldness", 0.45, 0.20, 0.80)
        );
        TraitSet traits = TraitSet.seeded(specs, 0.04);
        TraitSet next = traits.applyDeltas(Map.of("warmth", 0.50, "boldness", -0.50, "unknown", 0.2));
        assertEquals(0.74, next.get("warmth"), 0.0001);
        assertEquals(0.41, next.get("boldness"), 0.0001);
        TraitSet capped = next.applyDeltas(Map.of("warmth", 0.04));
        assertEquals(0.78, capped.get("warmth"), 0.0001);
        TraitSet atBound = new TraitSet(specs, Map.of("warmth", 0.79), 0.04).applyDeltas(Map.of("warmth", 0.04));
        assertEquals(0.80, atBound.get("warmth"), 0.0001);
    }

    @Test
    void resetReturnsToSeedAndSelfDescriptionFollowsTraits() {
        TraitSet traits = TraitSet.seeded(List.of(new TraitSpec("warmth", 0.70, 0.05, 0.95)), 0.04)
                .applyDeltas(Map.of("warmth", -0.04));
        assertEquals(0.66, traits.get("warmth"), 0.0001);
        TraitSet reset = traits.resetToSeed();
        assertEquals(0.70, reset.get("warmth"), 0.0001);
        assertTrue(reset.selfDescription().contains("warm"));
    }
}
