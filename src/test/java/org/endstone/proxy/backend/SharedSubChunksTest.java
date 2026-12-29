package org.endstone.proxy.backend;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class SharedSubChunksTest {

    @Test
    void equalSubChunksAreKeptOnce() {
        byte[] first = {9, 1, 0, 1, 2, 3};
        assertSame(first, SharedSubChunks.share(first));
        assertSame(first, SharedSubChunks.share(first.clone()));
    }

    @Test
    void differentSubChunksStayApart() {
        byte[] first = {9, 1, 0, 4, 5, 6};
        byte[] second = {9, 1, 0, 4, 5, 7};
        SharedSubChunks.share(first);
        byte[] shared = SharedSubChunks.share(second);
        assertNotSame(first, shared);
        assertArrayEquals(new byte[]{9, 1, 0, 4, 5, 7}, shared);
    }
}
