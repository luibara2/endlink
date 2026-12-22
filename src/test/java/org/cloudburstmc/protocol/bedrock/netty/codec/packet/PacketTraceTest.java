package org.cloudburstmc.protocol.bedrock.netty.codec.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.data.PacketRecipient;
import org.cloudburstmc.protocol.bedrock.packet.NetworkStackLatencyPacket;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PacketTraceTest {
    private final BedrockCodec codec = CanonicalProtocol.newest().codec();
    private final BedrockCodecHelper helper = codec.createHelper();

    @Test
    void aPacketIsDescribedFromItsBytes() {
        PacketTrace trace = new PacketTrace(4);
        NetworkStackLatencyPacket packet = new NetworkStackLatencyPacket();
        packet.setTimestamp(123456789L);
        packet.setFromServer(true);
        ByteBuf bytes = encode(packet);
        trace.add('>', "NetworkStackLatencyPacket", bytes.readableBytes(), id(packet), bytes);
        bytes.setZero(0, bytes.writerIndex());

        List<String> lines = lines(trace);

        assertEquals(2, lines.size());
        assertTrue(lines.get(1).contains("timestamp=123456789"), lines.get(1));
    }

    @Test
    void bytesThatNoLongerReadDoNotStopTheRest() {
        PacketTrace trace = new PacketTrace(4);
        NetworkStackLatencyPacket packet = new NetworkStackLatencyPacket();
        packet.setTimestamp(77L);
        trace.add('<', "NetworkStackLatencyPacket", 0, id(packet), Unpooled.EMPTY_BUFFER);
        ByteBuf bytes = encode(packet);
        trace.add('<', "NetworkStackLatencyPacket", bytes.readableBytes(), id(packet), bytes);

        List<String> lines = lines(trace);

        assertEquals(3, lines.size());
        assertTrue(lines.get(1).contains("not readable"), lines.get(1));
        assertTrue(lines.get(2).contains("timestamp=77"), lines.get(2));
    }

    @Test
    void aReusedSlotKeepsOnlyItsOwnBytes() {
        PacketTrace trace = new PacketTrace(1);
        NetworkStackLatencyPacket packet = new NetworkStackLatencyPacket();
        for (long timestamp : new long[]{Long.MAX_VALUE, 5L}) {
            packet.setTimestamp(timestamp);
            ByteBuf bytes = encode(packet);
            trace.add('<', "NetworkStackLatencyPacket", bytes.readableBytes(), id(packet), bytes);
        }
        trace.add('<', "Large", PacketTrace.DETAIL_BYTES + 1, 1, Unpooled.buffer());

        assertTrue(lines(trace).get(1).trim().endsWith(String.valueOf(PacketTrace.DETAIL_BYTES + 1)));
    }

    private int id(NetworkStackLatencyPacket packet) {
        return codec.getPacketDefinition(packet.getClass()).getId();
    }

    private ByteBuf encode(NetworkStackLatencyPacket packet) {
        ByteBuf out = Unpooled.buffer();
        codec.tryEncode(helper, out, packet);
        return out;
    }

    private List<String> lines(PacketTrace trace) {
        return trace.lines(codec, helper, PacketRecipient.BOTH, PacketRecipient.BOTH);
    }
}
