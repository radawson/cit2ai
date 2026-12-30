package net.cit2ai.personality;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersonalityLibraryTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsTxtAndMdAndStripsExtensions() throws Exception {
        Files.writeString(tempDir.resolve("blacksmith.txt"), "You are a smith.", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("TavernKeeper.md"), "You keep the tavern.", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("notes.yml"), "ignored", StandardCharsets.UTF_8);

        PersonalityLibrary library = new PersonalityLibrary(tempDir);
        library.reload();

        assertEquals(2, library.names().size());
        assertTrue(library.exists("blacksmith"));
        assertTrue(library.exists("tavernkeeper"));
        assertTrue(library.exists("blacksmith.txt"));
        assertEquals("You are a smith.", library.find("blacksmith").orElseThrow().text());
        assertEquals("You keep the tavern.", library.find("tavernkeeper.md").orElseThrow().text());
        assertFalse(library.exists("notes"));
    }

    @Test
    void reloadPicksUpEditedFiles() throws Exception {
        Path file = tempDir.resolve("guard.txt");
        Files.writeString(file, "First draft.", StandardCharsets.UTF_8);
        PersonalityLibrary library = new PersonalityLibrary(tempDir);
        library.reload();
        assertEquals("First draft.", library.find("guard").orElseThrow().text());

        Files.writeString(file, "Second draft.", StandardCharsets.UTF_8);
        library.reload();
        assertEquals("Second draft.", library.find("guard").orElseThrow().text());
    }

    @Test
    void frontMatterDelayMessagesAreStrippedFromPersonalityText() throws Exception {
        Files.writeString(tempDir.resolve("pirate.md"), """
                ---
                delay-messages:
                  considering:
                    - "<gray>{name} squints at the horizon...</gray>"
                  thinking:
                    - "{name} is still turning that over..."
                  fallback:
                    - "{name} lost the thread of the tale."
                ---
                You are a pirate captain.
                """, StandardCharsets.UTF_8);
        PersonalityLibrary library = new PersonalityLibrary(tempDir);
        library.reload();

        Personality pirate = library.find("pirate").orElseThrow();
        assertEquals("You are a pirate captain.", pirate.text());
        assertEquals("<gray>{name} squints at the horizon...</gray>", pirate.delayMessages().considering().getFirst());
        assertEquals("{name} is still turning that over...", pirate.delayMessages().thinking().getFirst());
        assertEquals("{name} lost the thread of the tale.", pirate.delayMessages().fallback().getFirst());
        assertFalse(pirate.text().contains("delay-messages"));
    }

    @Test
    void emptyFrontMatterDoesNotAbortReload() throws Exception {
        Files.writeString(tempDir.resolve("empty.md"), """
                ---
                ---
                You are a quiet guard.
                """, StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("smith.txt"), "You are a smith.", StandardCharsets.UTF_8);
        PersonalityLibrary library = new PersonalityLibrary(tempDir);
        library.reload();

        assertEquals("You are a quiet guard.", library.find("empty").orElseThrow().text());
        assertTrue(library.find("empty").orElseThrow().delayMessages().isEmpty());
        assertEquals("You are a smith.", library.find("smith").orElseThrow().text());
    }
}
