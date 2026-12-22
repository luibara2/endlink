package org.cloudburstmc.protocol.bedrock.netty.codec.packet;

import io.netty.buffer.ByteBuf;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import org.cloudburstmc.protocol.bedrock.PacketDirection;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.NetworkStackLatencyPacket;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BedrockPacketCodecTraceTest {
    @Test
    void packetsBothWaysAreDescribedAfterTheyAreGone() {
        EmbeddedChannel channel = channel(PacketDirection.CLIENT_BOUND);
        EmbeddedChannel other = channel(PacketDirection.SERVER_BOUND);

        channel.writeOutbound(BedrockPacketWrapper.create(0, 0, 0, latency(111L), null));
        channel.releaseOutbound();
        other.writeOutbound(BedrockPacketWrapper.create(0, 0, 0, latency(222L), null));
        BedrockPacketWrapper sent = other.readOutbound();
        ByteBuf bytes = sent.getPacketBuffer().copy();
        sent.release();
        channel.writeInbound(bytes);
        ReferenceCountUtil.release(channel.readInbound());

        List<String> lines = channel.pipeline().get(BedrockPacketCodec.class).traceLines();

        assertEquals(3, lines.size(), lines.toString());
        assertTrue(lines.get(1).contains("> NetworkStackLatencyPacket") && lines.get(1).contains("timestamp=111"), lines.get(1));
        assertTrue(lines.get(2).contains("< NetworkStackLatencyPacket") && lines.get(2).contains("timestamp=222"), lines.get(2));
        channel.finishAndReleaseAll();
        other.finishAndReleaseAll();
    }

    private static EmbeddedChannel channel(PacketDirection direction) {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.attr(PacketDirection.ATTRIBUTE).set(direction);
        BedrockPacketCodec_v3 codec = new BedrockPacketCodec_v3();
        codec.setCodec(CanonicalProtocol.newest().codec());
        channel.pipeline().addLast(codec);
        return channel;
    }

    private static NetworkStackLatencyPacket latency(long timestamp) {
        NetworkStackLatencyPacket packet = new NetworkStackLatencyPacket();
        packet.setTimestamp(timestamp);
        return packet;
    }
}
