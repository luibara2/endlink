package org.endstone.proxy.protocol.block;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SubChunkStorageTest {

    private static int[] randomBlocks(int kinds, long seed) {
        Random random = new Random(seed);
        int[] blocks = new int[SubChunkStorage.BLOCKS];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = 1000 + (i < kinds ? i : random.nextInt(kinds));
        }
        return blocks;
    }

    @Test
    void everyWidthIsReadBackExactly() {
        for (int kinds : new int[]{1, 2, 3, 7, 12, 25, 50, 200, 300}) {
            int[] blocks = randomBlocks(kinds, kinds);
            ByteBuf heap = Unpooled.buffer();
            heap.writeByte(42);
            SubChunkStorage.fromBlocks(blocks).write(heap);
            heap.writeByte(99);
            ByteBuf direct = Unpooled.directBuffer().writeBytes(heap.duplicate());
            for (ByteBuf in : List.of(heap, direct)) {
                ByteBuf again = in.duplicate();
                in.skipBytes(1);
                again.skipBytes(1);
                SubChunkStorage read = SubChunkStorage.read(in);
                int[] result = new int[SubChunkStorage.BLOCKS];
                for (int i = 0; i < result.length; i++) {
                    result[i] = read.blockAt(i);
                }
                assertArrayEquals(blocks, result);
                assertArrayEquals(read.palette(), SubChunkStorage.skipToPalette(again));
                assertEquals(in.readerIndex(), again.readerIndex());
                assertEquals(99, in.readUnsignedByte());
            }
        }
    }

    private static ByteBuf threeEntryLayer(int position, int entry) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte((2 << 1) | 1);
        for (int word = 0; word < 256; word++) {
            out.writeIntLE(word == position / 16 ? entry << (position % 16 * 2) : 0);
        }
        VarInts.writeInt(out, 3);
        for (int id = 1; id <= 3; id++) {
            VarInts.writeInt(out, id);
        }
        return out;
    }

    @Test
    void aPositionPastThePaletteIsRefused() {
        for (int position : new int[]{0, 15, 16, 2047, 4095}) {
            assertEquals(3, SubChunkStorage.read(threeEntryLayer(position, 2)).blockAt(position));
            assertThrows(IllegalArgumentException.class, () -> SubChunkStorage.read(threeEntryLayer(position, 3)));
        }
    }

    @Test
    void aTruncatedLayerIsRefused() {
        ByteBuf whole = threeEntryLayer(0, 1);
        assertThrows(IndexOutOfBoundsException.class, () -> SubChunkStorage.read(whole.slice(0, 500)));
        assertThrows(IndexOutOfBoundsException.class, () -> SubChunkStorage.skipToPalette(whole.slice(0, 500)));
    }

    @Test
    void repeatersAreFoundBehindSubChunksWithoutAny() {
        int repeater = RepeaterLocks.repeaterId(false, "south", 0, false);
        int[] blocks = randomBlocks(12, 5);
        blocks[SubChunkStorage.index(3, 4, 5)] = repeater;
        ByteBuf chunk = Unpooled.buffer();
        for (int[] section : List.of(randomBlocks(25, 1), blocks)) {
            chunk.writeByte(8);
            chunk.writeByte(2);
            SubChunkStorage.fromBlocks(section).write(chunk);
            SubChunkStorage.uniform(7).write(chunk);
        }
        List<List<RepeaterLocks.Found>> found = RepeaterLocks.read(chunk, 2, 2, -4, -1);
        assertEquals(List.of(List.of(), List.of(new RepeaterLocks.Found(Vector3i.from(35, -44, -11), repeater))), found);
        assertEquals(0, chunk.readerIndex());
    }
}
