package net.cit2ai.companion.mind;

import java.util.UUID;

public record PersonalityState(
        UUID companionId,
        TraitSet traits,
        String selfDescription,
        String seededFrom,
        long updatedAt
) {
    public PersonalityState {
        selfDescription = selfDescription == null ? "" : selfDescription.trim();
        seededFrom = seededFrom == null ? "" : seededFrom.trim();
    }

    public PersonalityState withTraits(TraitSet next, long when) {
        TraitSet traits = next == null ? this.traits : next;
        String description = traits == null ? selfDescription : traits.selfDescription();
        return new PersonalityState(companionId, traits, description, seededFrom, when);
    }

    public PersonalityState reseeded(TraitSet starter, String fingerprint, long when) {
        TraitSet traits = starter == null ? this.traits : starter;
        String description = traits == null ? "" : traits.selfDescription();
        String from = fingerprint == null ? "" : fingerprint.trim();
        return new PersonalityState(companionId, traits, description, from, when);
    }
}
