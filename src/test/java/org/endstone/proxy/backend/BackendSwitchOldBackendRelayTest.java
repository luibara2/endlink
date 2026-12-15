package org.endstone.proxy.backend;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.SetTimePacket;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.protocol.PacketTranslator;
import org.endstone.proxy.protocol.TranslationContext;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BackendSwitchOldBackendRelayTest {
    private final EmbeddedChannel clientChannel = new EmbeddedChannel();
    private final EmbeddedChannel oldChannel = new EmbeddedChannel(new BedrockPacketCodec_v3());
    private final EmbeddedChannel newChannel = new EmbeddedChannel(new BedrockPacketCodec_v3());

    private RecordingClient client;
    private ProxyConnection connection;
    private BackendSession oldBackend;
    private BackendSession newBackend;
    private BackendRelayPacketHandler oldHandler;

    @BeforeEach
    void setUp() {
        client = new RecordingClient(clientChannel.eventLoop());
        connection = new ProxyConnection(client, null, null, null, null, null);
        BedrockCodec codec = CanonicalProtocol.newest().codec();
        connection.setSessionProfile(new ProxySessionProfile(codec, codec, codec, new PassThroughTranslator()));
        client.setProxyConnection(connection);

        oldBackend = new BackendSession(new BedrockPeer(oldChannel, BackendSession::new), 0);
        oldBackend.setCodec(codec);
        oldBackend.setConnection(connection);
        assertTrue(connection.tryTrackConnectingBackend(oldBackend));
        assertTrue(connection.trySetBackend("old", oldBackend));
        oldHandler = handlerFor(oldBackend, "old");

        newBackend = new BackendSession(new BedrockPeer(newChannel, BackendSession::new), 0);
        newBackend.setCodec(codec);
        newBackend.setConnection(connection);
    }

    @AfterEach
    void close() {
        clientChannel.finishAndReleaseAll();
        oldChannel.finishAndReleaseAll();
        newChannel.finishAndReleaseAll();
    }

    @Test
    void theOldBackendKeepsReachingThePlayerWhileASwitchIsPending() {
        beginPendingSwitch();

        oldHandler.handlePacket(time(100));

        assertEquals(1, timesSent());
        assertSame(oldBackend, connection.backend());
    }

    @Test
    void theOldBackendIsDroppedOnceTheSwitchCommits() {
        beginPendingSwitch();
        oldHandler.handlePacket(time(100));
        client.sent.clear();

        BackendSession previous = connection.replaceBackend("new", newBackend);

        assertSame(oldBackend, previous);
        oldHandler.handlePacket(time(200));
        assertEquals(0, timesSent());
    }

    @Test
    void aSwitchThatFailsBeforeStartGameLeavesThePlayerOnTheOldBackend() {
        beginPendingSwitch();
        oldHandler.handlePacket(time(100));

        connection.clearPendingBackend(newBackend);
        connection.finishBackendSwitch();

        oldHandler.handlePacket(time(200));
        assertEquals(2, timesSent());
        assertSame(oldBackend, connection.backend());
        assertEquals("old", connection.backendName());
        assertNull(connection.pendingBackend());
    }

    @Test
    void anOldBackendOnAnotherProtocolThanTheTargetStaysSilentWhileThePendingSwitchLasts() {
        beginPendingSwitch();
        BedrockCodec other = CanonicalProtocol.newest().codec().toBuilder()
                .protocolVersion(CanonicalProtocol.newest().codec().getProtocolVersion() - 1)
                .build();
        oldBackend.setCodec(other);

        oldHandler.handlePacket(time(100));

        assertEquals(0, timesSent());
    }

    private void beginPendingSwitch() {
        assertEquals(ProxyConnection.SwitchStart.STARTED, connection.beginBackendSwitch("new"));
        assertTrue(connection.tryTrackConnectingBackend(newBackend));
        assertTrue(connection.trySetPendingBackend(newBackend));
    }

    private BackendRelayPacketHandler handlerFor(BackendSession backend, String name) {
        return new BackendRelayPacketHandler(connection, backend, name, null, null, null, null, null, null, null,
                null, null);
    }

    private static SetTimePacket time(int time) {
        SetTimePacket packet = new SetTimePacket();
        packet.setTime(time);
        return packet;
    }

    private long timesSent() {
        return client.sent.stream().filter(SetTimePacket.class::isInstance).count();
    }

    private static final class PassThroughTranslator implements PacketTranslator {
        @Override
        public BedrockPacket translateServerbound(BedrockPacket packet, TranslationContext context) {
            return packet;
        }

        @Override
        public BedrockPacket translateClientbound(BedrockPacket packet, TranslationContext context) {
            return packet;
        }

        @Override
        public org.cloudburstmc.protocol.bedrock.packet.AvailableCommandsPacket translateCommandTree(
                org.cloudburstmc.protocol.bedrock.packet.AvailableCommandsPacket packet, TranslationContext context) {
            return packet;
        }
    }

    private static final class RecordingClient implements ProxyClientSession {
        private final EventExecutor executor;
        private final List<BedrockPacket> sent = new ArrayList<>();
        private ProxySessionProfile profile;
        private ProxyConnection connection;

        RecordingClient(EventExecutor executor) {
            this.executor = executor;
        }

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
            return executor;
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public void sendPacket(BedrockPacket packet) {
            sent.add(packet);
        }

        @Override
        public void sendPacketImmediately(BedrockPacket packet) {
            sent.add(packet);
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
