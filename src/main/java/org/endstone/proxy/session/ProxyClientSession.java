package org.endstone.proxy.session;

import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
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

    ProxySessionProfile sessionProfile();

    void setSessionProfile(ProxySessionProfile sessionProfile);

    ProxyConnection proxyConnection();

    void setProxyConnection(ProxyConnection proxyConnection);
}
