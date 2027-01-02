package net.cit2ai.avatar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChunkTicketRefsTest {
    @Test
    void sharedChunkStaysHeldUntilTheLastOwnerReleases() {
        ChunkTicketRefs refs = new ChunkTicketRefs();
        assertEquals(1, refs.acquire("world", 2, 3));
        assertEquals(2, refs.acquire("world", 2, 3));
        assertEquals(1, refs.release("world", 2, 3));
        assertEquals(1, refs.count("world", 2, 3));
        assertEquals(0, refs.release("world", 2, 3));
        assertEquals(0, refs.count("world", 2, 3));
    }
}
