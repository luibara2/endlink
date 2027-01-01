package org.endstone.proxy.palette;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.endstone.proxy.protocol.block.SubChunkStorage;

import java.util.Map;

public final class ChunkBiomeRewriter {
    private static final int BLOCKS_PER_SECTION = 4096;
    private static final int COPY_LAST_BIOME = (127 << 1) | 1;

    private ChunkBiomeRewriter() {
    }

    public static void rewrite(LevelChunkPacket chunk, Map<Integer, Integer> ids) {
        ByteBuf data = chunk.getData();
        if (ids.isEmpty() || data == null || chunk.isCachingEnabled()) {
            return;
        }
        ByteBuf rewritten = rewrite(data, chunk.isRequestSubChunks() ? 0 : chunk.getSubChunksLength(), ids);
        if (rewritten != null) {
            chunk.setData(rewritten);
            data.release();
        }
    }

    static ByteBuf rewrite(ByteBuf data, int subChunks, Map<Integer, Integer> ids) {
        ByteBuf in = data.slice();
        ByteBuf out = Unpooled.buffer(in.readableBytes() + 64);
        boolean changed = false;
        try {
            for (int i = 0; i < subChunks; i++) {
                skipSubChunk(in);
            }
            out.writeBytes(in, 0, in.readerIndex());
            while (in.isReadable() && (in.getUnsignedByte(in.readerIndex()) & 1) == 1) {
                changed |= rewriteSection(in, out, ids);
            }
            out.writeBytes(in);
        } catch (IndexOutOfBoundsException | IllegalArgumentException | ArithmeticException malformed) {
            changed = false;
        }
        if (!changed) {
            out.release();
            return null;
        }
        return out;
    }

    private static boolean rewriteSection(ByteBuf in, ByteBuf out, Map<Integer, Integer> ids) {
        int header = in.readUnsignedByte();
        out.writeByte(header);
        if (header == COPY_LAST_BIOME) {
            return false;
        }
        int bits = header >>> 1;
        int size = 1;
        if (bits > 0) {
            out.writeBytes(in, wordBytes(bits));
            size = paletteSize(in);
            VarInts.writeInt(out, size);
        }
        boolean changed = false;
        for (int i = 0; i < size; i++) {
            int id = VarInts.readInt(in);
            Integer clientId = ids.get(id);
            changed |= clientId != null;
            VarInts.writeInt(out, clientId == null ? id : clientId);
        }
        return changed;
    }

    private static void skipSubChunk(ByteBuf in) {
        int version = in.readUnsignedByte();
        int storages = switch (version) {
            case 1 -> 1;
            case 8, 9 -> in.readUnsignedByte();
            default -> throw new IllegalArgumentException("sub-chunk version " + version);
        };
        if (version == 9) {
            in.skipBytes(1);
        }
        for (int i = 0; i < storages; i++) {
            SubChunkStorage.read(in);
        }
    }

    private static int wordBytes(int bits) {
        if (bits > 16) {
            throw new IllegalArgumentException("bits per block " + bits);
        }
        int perWord = 32 / bits;
        return (BLOCKS_PER_SECTION + perWord - 1) / perWord * 4;
    }

    private static int paletteSize(ByteBuf in) {
        int size = VarInts.readInt(in);
        if (size <= 0 || size > BLOCKS_PER_SECTION) {
            throw new IllegalArgumentException("palette size " + size);
        }
        return size;
    }
}
