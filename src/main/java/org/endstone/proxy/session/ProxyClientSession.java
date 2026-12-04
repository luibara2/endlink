package org.endstone.proxy.session;

import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.endstone.proxy.backend.ProxyConnection;

import java.net.SocketAddress;

/**
 * The client-facing session operations used by the proxy core.
 *
 * <p>The ordinary Bedrock listener implements this interface, while other frontends can provide the
 * same canonical packet boundary without pretending to be a RakNet connection.</p>
 */
public interface ProxyClientSession {
    SocketAddress getSocketAddress();

    BedrockCodec clientCodec();

    BedrockCodecHelper codecHelper();

    EventExecutor executor();

    boolean isConnected();

    void sendPacket(BedrockPacket packet);

    void sendPacketImmediately(BedrockPacket packet);

    void disconnect(CharSequence reason);

    void setPacketHandler(BedrockPacketHandler packetHandler);

    /**
     * The wrapper of the packet currently being handled on this session, or null outside packet
     * handling. The wrapper's buffer is recycled once the packet finishes through the proxy, so a
     * caller that needs the bytes beyond that must copy them while the packet is still in flight.
     */
    default BedrockPacketWrapper currentInboundPacket() {
        return null;
    }

    /**
     * Identifies this client connection for {@link org.endstone.proxy.plugin.TrafficListener}s, or -1
     * when the session is not given one.
     */
    default long connectionId() {
        return -1;
    }

    ProxySessionProfile sessionProfile();

    void setSessionProfile(ProxySessionProfile sessionProfile);

    ProxyConnection proxyConnection();

    void setProxyConnection(ProxyConnection proxyConnection);
}
