package org.endstone.proxy.backend;

import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.ImmediateEventExecutor;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

import static org.junit.jupiter.api.Assertions.assertSame;

final class ProxyClientSessionTest {
    @Test
    void proxyConnectionAcceptsATransportNeutralClientSession() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        ProxySessionProfile profile = new ProxySessionProfile(null, null, null, null);

        client.setProxyConnection(connection);
        connection.setSessionProfile(profile);

        assertSame(client, connection.client());
        assertSame(connection, client.proxyConnection());
        assertSame(profile, client.sessionProfile());
    }

    private static final class TestClientSession implements ProxyClientSession {
        private ProxySessionProfile profile;
        private ProxyConnection connection;

        @Override
        public SocketAddress getSocketAddress() {
            return InetSocketAddress.createUnresolved("client.example", 19132);
        }

        @Override
        public BedrockCodec clientCodec() {
            return null;
        }

        @Override
        public BedrockCodecHelper codecHelper() {
            return null;
        }

        @Override
        public EventExecutor executor() {
            return ImmediateEventExecutor.INSTANCE;
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public void sendPacket(BedrockPacket packet) {
        }

        @Override
        public void sendPacketImmediately(BedrockPacket packet) {
        }

        @Override
        public void disconnect(CharSequence reason) {
        }

        @Override
        public void setPacketHandler(BedrockPacketHandler packetHandler) {
        }

        @Override
        public ProxySessionProfile sessionProfile() {
            return profile;
        }

        @Override
        public void setSessionProfile(ProxySessionProfile sessionProfile) {
            profile = sessionProfile;
        }

        @Override
        public ProxyConnection proxyConnection() {
            return connection;
        }

        @Override
        public void setProxyConnection(ProxyConnection proxyConnection) {
            connection = proxyConnection;
        }
    }
}
