package net.cit2ai.storage;

public record MigrationReport(
        boolean alreadyMigrated,
        int bindings,
        int waypoints,
        int emotes,
        int conversationTurns,
        int playerMemories,
        int worldFacts,
        int relationshipNotes,
        int conversationSummaries,
        int skippedBindingFiles
) {
    public static MigrationReport skipped() {
        return new MigrationReport(true, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public String summary() {
        if (alreadyMigrated) {
            return "Legacy file migration already completed; original files were left unchanged.";
        }
        return "Migrated " + bindings + " NPC bindings (" + waypoints + " waypoints, " + emotes + " emotes), "
                + conversationTurns + " conversation turns, "
                + playerMemories + " player memories, "
                + worldFacts + " world facts, "
                + relationshipNotes + " relationship notes, "
                + conversationSummaries + " conversation summaries"
                + (skippedBindingFiles == 0 ? "" : ", skipped " + skippedBindingFiles + " unreadable binding files")
                + ". Original files were left in place.";
    }
}
