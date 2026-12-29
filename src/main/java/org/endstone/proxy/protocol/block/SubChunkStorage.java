package org.endstone.proxy.protocol.block;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.common.util.VarInts;

import java.nio.ByteOrder;

/**
 * One block storage layer of a sub-chunk, kept packed the way it arrived.
 *
 * <p>{@link SubChunkPaletteRewriter} only ever rewrites palette entries, which is enough when every
 * block of a kind becomes the same new block. Stair corners are not like that: two stairs sharing a
 * palette entry can need different corner values, so the entry they point at has to change per
 * position, which means unpacking the bit array and packing it again.
 *
 * <p>Bedrock packs the 4096 positions into 32-bit words, {@code 32 / bitsPerBlock} of them per word,
 * low bits first, with the remainder of each word unused — 3, 5 and 6 bits per block each waste two
 * bits per word. Positions are indexed {@code (x << 8) | (z << 4) | y}, so a sub-chunk is an X-major,
 * then Z, then Y walk. Valid widths are 1, 2, 3, 4, 5, 6, 8 and 16 bits; a width of 0 means the whole
 * sub-chunk is one block and no words are written at all.
 */
public final class SubChunkStorage {

    static final int BLOCKS = 4096;

    /** The widths Bedrock will read, smallest first. */
    private static final int[] WIDTHS = {1, 2, 3, 4, 5, 6, 8, 16};

    private static final int[] NO_WORDS = new int[0];

    private int bitsPerBlock;
    private int blocksPerWord;
    private int mask;
    private int[] words;
    private int[] palette;

    private SubChunkStorage(int bitsPerBlock, int[] words, int[] palette) {
        useWidth(bitsPerBlock, words);
        this.palette = palette;
    }

    private void useWidth(int bitsPerBlock, int[] words) {
        this.bitsPerBlock = bitsPerBlock;
        this.blocksPerWord = bitsPerBlock == 0 ? 0 : 32 / bitsPerBlock;
        this.mask = (1 << bitsPerBlock) - 1;
        this.words = words;
    }

    private static int wordCount(int bitsPerBlock) {
        int blocksPerWord = 32 / bitsPerBlock;
        return (BLOCKS + blocksPerWord - 1) / blocksPerWord;
    }

    int entryAt(int index) {
        if (bitsPerBlock == 0) {
            return 0;
        }
        int word = index / blocksPerWord;
        return (words[word] >>> ((index - word * blocksPerWord) * bitsPerBlock)) & mask;
    }

    private static void put(int[] words, int bitsPerBlock, int index, int entry) {
        int blocksPerWord = 32 / bitsPerBlock;
        int word = index / blocksPerWord;
        int shift = (index - word * blocksPerWord) * bitsPerBlock;
        words[word] = (words[word] & ~(((1 << bitsPerBlock) - 1) << shift)) | (entry << shift);
    }

    SubChunkStorage copy() {
        return new SubChunkStorage(bitsPerBlock, words.clone(), palette);
    }

    void set(int index, int runtimeId) {
        if (blockAt(index) == runtimeId) {
            return;
        }
        int entry = -1;
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == runtimeId) {
                entry = i;
                break;
            }
        }
        if (entry < 0) {
            entry = palette.length;
            palette = java.util.Arrays.copyOf(palette, entry + 1);
            palette[entry] = runtimeId;
            if (entry > mask) {
                widen(widthFor(palette.length));
            }
        }
        put(words, bitsPerBlock, index, entry);
    }

    private void widen(int width) {
        int[] wider = new int[wordCount(width)];
        if (bitsPerBlock != 0) {
            for (int index = 0; index < BLOCKS; index++) {
                put(wider, width, index, entryAt(index));
            }
        }
        useWidth(width, wider);
    }

    /** The block at {@code (x << 8) | (z << 4) | y}, as a network id. */
    public int blockAt(int index) {
        return palette[entryAt(index)];
    }

    public int[] palette() {
        return palette;
    }

    /** Replaces the block at one position, extending the palette if the id is new. */
    public SubChunkStorage withBlockAt(int index, int runtimeId) {
        if (blockAt(index) == runtimeId) {
            return this;
        }
        SubChunkStorage changed = copy();
        changed.set(index, runtimeId);
        return changed;
    }

    /** A storage holding {@code runtimeIds[index]} at each position, with the palette they need. */
    public static SubChunkStorage fromBlocks(int[] runtimeIds) {
        if (runtimeIds.length != BLOCKS) {
            throw new IllegalArgumentException("a storage holds " + BLOCKS + " blocks, not " + runtimeIds.length);
        }
        int[] positions = new int[BLOCKS];
        java.util.Map<Integer, Integer> entries = new java.util.HashMap<>();
        int[] palette = new int[8];
        int size = 0;
        int lastId = 0;
        int lastEntry = -1;
        for (int index = 0; index < BLOCKS; index++) {
            int id = runtimeIds[index];
            if (lastEntry < 0 || id != lastId) {
                Integer entry = entries.get(id);
                if (entry == null) {
                    if (size == palette.length) {
                        palette = java.util.Arrays.copyOf(palette, size * 2);
                    }
                    palette[size] = id;
                    entry = size++;
                    entries.put(id, entry);
                }
                lastId = id;
                lastEntry = entry;
            }
            positions[index] = lastEntry;
        }
        if (size == 1) {
            return uniform(palette[0]);
        }
        int width = widthFor(size);
        int[] words = new int[wordCount(width)];
        for (int index = 0; index < BLOCKS; index++) {
            put(words, width, index, positions[index]);
        }
        return new SubChunkStorage(width, words, java.util.Arrays.copyOf(palette, size));
    }

    /** A storage holding one block everywhere. */
    public static SubChunkStorage uniform(int runtimeId) {
        return new SubChunkStorage(0, NO_WORDS, new int[]{runtimeId});
    }

    public static int index(int x, int y, int z) {
        return (x << 8) | (z << 4) | y;
    }

    /**
     * Reads one storage layer, advancing {@code in} past it.
     *
     * @throws IllegalArgumentException if the layer is not a shape Bedrock can have written
     */
    public static SubChunkStorage read(ByteBuf in) {
        int header = in.readUnsignedByte();
        int bitsPerBlock = header >>> 1;

        if (bitsPerBlock == 0) {
            int[] palette = readPalette(in);
            if (palette.length != 1) {
                throw new IllegalArgumentException("a uniform storage must have one palette entry");
            }
            return new SubChunkStorage(0, NO_WORDS, palette);
        }
        if (!isValidWidth(bitsPerBlock)) {
            throw new IllegalArgumentException("bitsPerBlock " + bitsPerBlock);
        }

        int[] words = new int[wordCount(bitsPerBlock)];
        int byteCount = words.length * Integer.BYTES;
        in.nioBuffer(in.readerIndex(), byteCount).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(words);
        in.skipBytes(byteCount);

        SubChunkStorage storage = new SubChunkStorage(bitsPerBlock, words, readPalette(in));
        if (storage.palette.length <= storage.mask) {
            storage.checkEntries();
        }
        return storage;
    }

    private void checkEntries() {
        int entries = palette.length;
        int left = BLOCKS;
        for (int packed : words) {
            int count = Math.min(blocksPerWord, left);
            for (int i = 0; i < count; i++) {
                if ((packed & mask) >= entries) {
                    throw new IllegalArgumentException("position points past the palette");
                }
                packed >>>= bitsPerBlock;
            }
            left -= count;
        }
    }

    static int[] skipToPalette(ByteBuf in) {
        int bitsPerBlock = in.readUnsignedByte() >>> 1;
        if (bitsPerBlock != 0) {
            if (!isValidWidth(bitsPerBlock)) {
                throw new IllegalArgumentException("bitsPerBlock " + bitsPerBlock);
            }
            in.skipBytes(wordCount(bitsPerBlock) * Integer.BYTES);
        }
        return readPalette(in);
    }

    /** Writes this storage in the narrowest width its palette fits in. */
    public void write(ByteBuf out) {
        if (palette.length == 1) {
            out.writeByte(1); // width 0, network ids
            VarInts.writeInt(out, 1);
            VarInts.writeInt(out, palette[0]);
            return;
        }

        int width = widthFor(palette.length);
        out.writeByte((width << 1) | 1);
        int[] packed = words;
        if (width != bitsPerBlock) {
            packed = new int[wordCount(width)];
            for (int index = 0; index < BLOCKS; index++) {
                put(packed, width, index, entryAt(index));
            }
        }
        for (int word : packed) {
            out.writeIntLE(word);
        }

        VarInts.writeInt(out, palette.length);
        for (int id : palette) {
            VarInts.writeInt(out, id);
        }
    }

    private static int[] readPalette(ByteBuf in) {
        int size = VarInts.readInt(in);
        if (size <= 0 || size > BLOCKS) {
            throw new IllegalArgumentException("palette size " + size);
        }
        int[] palette = new int[size];
        for (int i = 0; i < size; i++) {
            palette[i] = VarInts.readInt(in);
        }
        return palette;
    }

    private static boolean isValidWidth(int bitsPerBlock) {
        for (int width : WIDTHS) {
            if (width == bitsPerBlock) {
                return true;
            }
        }
        return false;
    }

    private static int widthFor(int paletteSize) {
        for (int width : WIDTHS) {
            if ((1 << width) >= paletteSize) {
                return width;
            }
        }
        throw new IllegalArgumentException("palette of " + paletteSize + " does not fit any width");
    }
}
