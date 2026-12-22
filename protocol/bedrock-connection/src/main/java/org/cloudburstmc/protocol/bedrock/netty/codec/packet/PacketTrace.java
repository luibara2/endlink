package org.cloudburstmc.protocol.bedrock.netty.codec.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.util.ReferenceCountUtil;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.data.PacketRecipient;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

import java.util.ArrayList;
import java.util.List;

public final class PacketTrace {
    public static final int SIZE = Integer.getInteger("bedrock.traceSize", 0);
    public static final int DETAIL_BYTES = Integer.getInteger("bedrock.traceDetailBytes", 512);
    private static final int DETAIL_CHARS = 400;

    private final long[] at;
    private final char[] direction;
    private final String[] name;
    private final int[] bytes;
    private final int[] packetId;
    private final byte[][] payload;
    private final int[] payloadLength;
    private int next;
    private long total;
    private long totalBytesOut;
    private long totalBytesIn;

    PacketTrace(int size) {
        this.at = new long[size];
        this.direction = new char[size];
        this.name = new String[size];
        this.bytes = new int[size];
        this.packetId = new int[size];
        this.payload = new byte[size][];
        this.payloadLength = new int[size];
    }

    synchronized void add(char direction, String name, int bytes, int packetId, ByteBuf payload) {
        int i = this.next;
        this.at[i] = System.currentTimeMillis();
        this.direction[i] = direction;
        this.name[i] = name;
        this.bytes[i] = bytes;
        this.packetId[i] = packetId;
        this.payloadLength[i] = -1;
        if (payload != null && bytes <= DETAIL_BYTES) {
            int length = payload.readableBytes();
            byte[] kept = this.payload[i];
            if (kept == null || kept.length < length) {
                kept = new byte[Math.max(64, Integer.highestOneBit(Math.max(1, length - 1)) << 1)];
                this.payload[i] = kept;
            }
            payload.getBytes(payload.readerIndex(), kept, 0, length);
            this.payloadLength[i] = length;
        }
        this.next = (i + 1) % this.at.length;
        this.total++;
        if (direction == '>') {
            this.totalBytesOut += bytes;
        } else {
            this.totalBytesIn += bytes;
        }
    }

    private String describe(int i, BedrockCodec codec, BedrockCodecHelper helper, PacketRecipient recipient) {
        BedrockPacket packet = null;
        try {
            packet = codec.tryDecode(helper, Unpooled.wrappedBuffer(this.payload[i], 0, this.payloadLength[i]),
                    this.packetId[i], recipient);
            String text = String.valueOf(packet).replace('\n', ' ').replace('\r', ' ');
            return text.length() > DETAIL_CHARS ? text.substring(0, DETAIL_CHARS) + "..." : text;
        } catch (Throwable t) {
            return "(not readable: " + t + ")";
        } finally {
            ReferenceCountUtil.safeRelease(packet);
        }
    }

    synchronized List<String> lines(BedrockCodec codec, BedrockCodecHelper helper,
                                    PacketRecipient inbound, PacketRecipient outbound) {
        List<String> out = new ArrayList<>();
        out.add("packets traced " + this.total + ", bytes out " + this.totalBytesOut + ", bytes in " + this.totalBytesIn
                + " (> sent to the remote, < received from it)");
        int size = this.at.length;
        int count = (int) Math.min(this.total, size);
        long last = count == 0 ? 0 : this.at[(this.next - 1 + size) % size];
        for (int k = count; k > 0; k--) {
            int i = (this.next - k + size) % size;
            StringBuilder line = new StringBuilder();
            line.append(String.format("%8.3fs %c %-42s %8d", (this.at[i] - last) / 1000.0, this.direction[i], this.name[i], this.bytes[i]));
            if (this.payloadLength[i] >= 0) {
                line.append("  ").append(describe(i, codec, helper, this.direction[i] == '>' ? outbound : inbound));
            }
            out.add(line.toString());
        }
        return out;
    }
}
