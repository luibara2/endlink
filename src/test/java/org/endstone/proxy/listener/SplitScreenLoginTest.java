package org.endstone.proxy.listener;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.SubClientLoginPacket;
import org.endstone.proxy.config.ProxyConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SplitScreenLoginTest {

    @Test
    void aGuestArrivingBeforeTheHostIsInTheWorldIsTurnedAwayAlone() throws Exception {
        Harness harness = new Harness(new Properties());

        harness.receive(new SubClientLoginPacket());

        assertTrue(harness.channel.isOpen(), "the host's connection must survive");
        assertEquals(1, harness.sent.size());
        assertEquals(1, harness.sent.get(0).getSenderSubClientId());
        assertEquals(0, harness.sent.get(0).getTargetSubClientId());
        assertInstanceOf(DisconnectPacket.class, harness.sent.get(0).getPacket());

        harness.receive(new SubClientLoginPacket());
        assertEquals(2, harness.sent.size(), "a guest can try again");
        harness.close();
    }

    @Test
    void splitScreenCanBeTurnedOff() throws Exception {
        Properties properties = new Properties();
        properties.setProperty("join.splitScreen", "false");
        Harness harness = new Harness(properties);

        harness.receive(new SubClientLoginPacket());

        assertTrue(harness.channel.isOpen());
        assertEquals(PlayStatusPacket.Status.FAILED_SERVER_FULL_SUB_CLIENT,
                ((PlayStatusPacket) harness.sent.get(0).getPacket()).getStatus());
        harness.close();
    }

    private static final class Harness {
        private final EmbeddedChannel channel = new EmbeddedChannel();
        private final List<BedrockPacketWrapper> sent = new ArrayList<>();
        private final ChannelHandlerContext context;

        private Harness(Properties properties) {
            ProxyConfig config = ProxyConfig.from(properties);
            BedrockProxyListener listener = new BedrockProxyListener(config);
            channel.pipeline().addLast(listener.serverInitializer(null, null, null, null, config.security()));
            channel.pipeline().fireChannelActive();
            channel.pipeline().addLast(new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
                    sent.add((BedrockPacketWrapper) message);
                    promise.setSuccess();
                }
            });
            context = channel.pipeline().context(BedrockPeer.NAME);
        }

        private void receive(BedrockPacket packet) throws Exception {
            ((BedrockPeer) context.handler())
                    .channelRead(context, BedrockPacketWrapper.create(0, 0, 1, packet, null));
            channel.runPendingTasks();
            channel.checkException();
        }

        private void close() {
            channel.close();
            channel.runPendingTasks();
            channel.checkException();
            channel.finishAndReleaseAll();
        }
    }
}
