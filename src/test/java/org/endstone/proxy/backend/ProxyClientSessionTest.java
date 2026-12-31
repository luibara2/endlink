package org.endstone.proxy.backend;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.ImmediateEventExecutor;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.endstone.proxy.auth.AuthData;
import org.endstone.proxy.auth.ClientLogin;
import org.endstone.proxy.config.BackendConfig;
import org.endstone.proxy.crypto.BedrockCrypto;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;
import org.endstone.proxy.verification.PendingJoinRegistry;
import org.jose4j.json.internal.json_simple.JSONObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.KeyPair;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProxyClientSessionTest {
    @Test
    void proxyConnectionAcceptsATransportNeutralClientSession() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        ProxySessionProfile profile = new ProxySessionProfile(null, null, null, null);

        client.setProxyConnection(connection);
        connection.setSessionProfile(profile);

        assertSame(client, connection.clientSession());
        assertSame(connection, client.proxyConnection());
        assertSame(profile, client.sessionProfile());
    }

    @Test
    void closeDuringBackendHandshakePreventsLateAttachment() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        EmbeddedChannel channel = new EmbeddedChannel();
        BedrockPeer peer = new BedrockPeer(channel, BackendSession::new);
        BackendSession backend = new BackendSession(peer, 0);

        assertTrue(connection.tryTrackConnectingBackend(backend));
        client.disconnect("client left");
        connection.closeBackend("client left");

        assertFalse(connection.trySetBackend("default", backend));
        assertNull(connection.backend());
        assertNull(connection.connectingBackend());
        assertFalse(channel.isActive());
        channel.finishAndReleaseAll();
    }

    @Test
    void installingAnotherInitialBackendClosesTheOneItReplaces() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        EmbeddedChannel firstChannel = new EmbeddedChannel();
        EmbeddedChannel secondChannel = new EmbeddedChannel();
        BackendSession first = new BackendSession(new BedrockPeer(firstChannel, BackendSession::new), 0);
        BackendSession second = new BackendSession(new BedrockPeer(secondChannel, BackendSession::new), 0);

        assertTrue(connection.tryTrackConnectingBackend(first));
        assertTrue(connection.trySetBackend("hub", first));
        assertTrue(connection.tryTrackConnectingBackend(second));
        assertTrue(connection.trySetBackend("afk", second));
        firstChannel.runPendingTasks();

        assertSame(second, connection.backend());
        assertFalse(firstChannel.isActive());
        assertTrue(secondChannel.isActive());
        assertTrue(client.isConnected());
        firstChannel.finishAndReleaseAll();
        secondChannel.finishAndReleaseAll();
    }

    @Test
    void aLateReportFromAnEarlierJoinAttemptIsNotClaimed() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);

        long first = connection.beginJoinAttempt();
        assertTrue(connection.claimJoinFailure(first));
        assertFalse(connection.claimJoinFailure(first));
        long second = connection.beginJoinAttempt();

        assertFalse(connection.claimJoinFailure(first));
        assertTrue(connection.claimJoinFailure(second));
    }

    @Test
    void aSecondReportFromADeadAttemptDoesNotDialAnotherBackend() throws Exception {
        TestClientSession client = new TestClientSession();
        KeyPair keyPair = BedrockCrypto.createKeyPair();
        ClientLogin login = new ClientLogin(
                new AuthData("*Player", UUID.randomUUID(), "12345"),
                new JSONObject(),
                keyPair.getPublic()
        );
        ProxyConnection connection = new ProxyConnection(client, null, login, keyPair, new LoginPacket(), null);
        BackendConfig hub = new BackendConfig("hub", InetSocketAddress.createUnresolved("127.0.0.1", 1));
        BackendConfig afk = new BackendConfig("afk", InetSocketAddress.createUnresolved("127.0.0.1", 2));
        LinkedBlockingQueue<Long> dials = new LinkedBlockingQueue<>();
        JoinFailover joinFailover = new JoinFailover((dialled, backend) -> dials.add(dialled.beginJoinAttempt()));
        connection.beginJoinSequence(List.of(hub, afk));
        long first = connection.beginJoinAttempt();

        assertTrue(joinFailover.handleJoinFailure(connection, "skygen", "unreachable", first));
        Long second = dials.poll(5, TimeUnit.SECONDS);
        assertTrue(joinFailover.handleJoinFailure(connection, "skygen", "disconnect.lost", first));

        assertNull(dials.poll(200, TimeUnit.MILLISECONDS));
        assertSame(afk, connection.nextJoinCandidate());
        assertTrue(second != null && second == first + 1);
    }

    @Test
    void aFailureOutsideTheJoinSequenceIsLeftToTheCallerWhateverItsAttempt() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        JoinFailover joinFailover = new JoinFailover((dialled, backend) -> { });
        long first = connection.beginJoinAttempt();
        connection.beginJoinAttempt();

        assertFalse(joinFailover.handleJoinFailure(connection, "hub", "disconnect.lost", first));
    }

    @Test
    void backendCreatedAfterClientCloseIsRejectedFromTracking() {
        TestClientSession client = new TestClientSession();
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        EmbeddedChannel channel = new EmbeddedChannel();
        BedrockPeer peer = new BedrockPeer(channel, BackendSession::new);
        BackendSession backend = new BackendSession(peer, 0);
        client.disconnect("client left before dial completed");

        assertFalse(connection.tryTrackConnectingBackend(backend));
        connection.abandonBackend(backend, "client left before dial completed");

        assertNull(connection.connectingBackend());
        assertFalse(channel.isActive());
        channel.finishAndReleaseAll();
    }

    @Test
    void rejectedLoginDetachesBeforeStartingTheNextCandidate() throws Exception {
        TestClientSession client = new TestClientSession();
        KeyPair keyPair = BedrockCrypto.createKeyPair();
        ClientLogin login = new ClientLogin(
                new AuthData("*Player", UUID.randomUUID(), "12345"),
                new JSONObject(),
                keyPair.getPublic()
        );
        ProxyConnection connection = new ProxyConnection(
                client,
                null,
                login,
                keyPair,
                new LoginPacket(),
                null
        );
        EmbeddedChannel failedChannel = new EmbeddedChannel();
        EmbeddedChannel healthyChannel = new EmbeddedChannel();
        BackendSession failed = backend(failedChannel);
        BackendSession healthy = backend(healthyChannel);
        PendingJoinRegistry pendingJoins = new PendingJoinRegistry(Clock.systemUTC(), 60_000);
        AtomicBoolean failureCalled = new AtomicBoolean();
        BackendActivation activation = new BackendActivation() {
            @Override
            public void onReady(BackendSession backend) {
            }

            @Override
            public void onStartGame(BackendSession backend) {
            }

            @Override
            public void onFailure(BackendSession backend, Exception exception) {
                assertNull(connection.connectingBackend());
                assertEquals(0, pendingJoins.size());
                assertTrue(connection.tryTrackConnectingBackend(healthy));
                failureCalled.set(true);
            }
        };
        BackendInitialPacketHandler handler = new BackendInitialPacketHandler(
                connection,
                failed,
                "rejected",
                pendingJoins,
                true,
                null,
                null,
                null,
                null,
                activation,
                null,
                null,
                null,
                null,
                null,
                null
        );
        assertTrue(connection.tryTrackConnectingBackend(failed));
        var pendingJoin = pendingJoins.register(login.authData(), "rejected", client.getSocketAddress());
        Field pendingJoinField = BackendInitialPacketHandler.class.getDeclaredField("pendingJoin");
        pendingJoinField.setAccessible(true);
        pendingJoinField.set(handler, pendingJoin);
        assertEquals(1, pendingJoins.size());
        PlayStatusPacket rejected = new PlayStatusPacket();
        rejected.setStatus(PlayStatusPacket.Status.LOGIN_FAILED_SERVER_OLD);

        handler.handle(rejected);

        assertTrue(failureCalled.get());
        assertSame(healthy, connection.connectingBackend());
        assertFalse(failedChannel.isActive());
        connection.abandonBackend(healthy, "test complete");
        failedChannel.finishAndReleaseAll();
        healthyChannel.finishAndReleaseAll();
    }

    @Test
    void leavingWhileTheBackendIsConnectingReleasesThePendingJoin() {
        PendingJoinFixture join = new PendingJoinFixture();
        join.receiveNetworkSettings();
        assertEquals(1, join.pendingJoins.size());

        join.client.disconnect("client left");
        join.connection.closeBackend("client left");

        join.assertCanJoinAgain();
    }

    @Test
    void leavingDuringASwitchReleasesThePendingJoin() {
        PendingJoinFixture join = new PendingJoinFixture();
        assertTrue(join.connection.trySetPendingBackend(join.backend));
        join.receiveNetworkSettings();
        assertEquals(1, join.pendingJoins.size());

        join.client.disconnect("client left");
        join.connection.closeBackend("client left");

        join.assertCanJoinAgain();
    }

    @Test
    void leavingAfterPromotionReleasesThePendingJoinBeforeTheChannelCloses() {
        PendingJoinFixture join = new PendingJoinFixture();
        join.receiveNetworkSettings();
        assertTrue(join.connection.trySetBackend("hub", join.backend));
        assertEquals(1, join.pendingJoins.size());

        join.client.disconnect("client left");
        join.connection.closeBackend("client left");

        join.assertCanJoinAgain();
    }

    @Test
    void abandoningABackendReleasesThePendingJoin() {
        PendingJoinFixture join = new PendingJoinFixture();
        join.receiveNetworkSettings();
        assertEquals(1, join.pendingJoins.size());

        join.connection.abandonBackend(join.backend, "replaced");

        join.assertCanJoinAgain();
    }

    @Test
    void leavingWhileThePendingJoinIsBeingRegisteredReleasesIt() {
        PendingJoinFixture join = new PendingJoinFixture();
        join.client.beforeAddressIsRead = () -> {
            join.client.disconnect("client left");
            join.connection.closeBackend("client left");
        };

        join.receiveNetworkSettings();

        join.assertCanJoinAgain();
    }

    private static EmbeddedChannel backendChannel() {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast(CompressionCodec.NAME, new ChannelInboundHandlerAdapter());
        channel.pipeline().addLast(BedrockPacketCodec.NAME, new BedrockPacketCodec_v3());
        channel.pipeline().addLast(new ChannelOutboundHandlerAdapter() {
            @Override
            public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
                ReferenceCountUtil.release(message);
                promise.trySuccess();
            }
        });
        return channel;
    }

    private static final class PendingJoinFixture {
        private final TestClientSession client = new TestClientSession();
        private final PendingJoinRegistry pendingJoins = new PendingJoinRegistry(Clock.systemUTC(), 60_000);
        private final EmbeddedChannel channel = backendChannel();
        private final BackendSession backend = ProxyClientSessionTest.backend(channel);
        private final AuthData player = new AuthData("*Player", UUID.randomUUID(), "12345");
        private final ProxyConnection connection;
        private final BackendInitialPacketHandler handler;

        private PendingJoinFixture() {
            KeyPair keyPair = BedrockCrypto.createKeyPair();
            ClientLogin login = new ClientLogin(player, new JSONObject(), keyPair.getPublic());
            connection = new ProxyConnection(client, null, login, keyPair, new LoginPacket(), null);
            BedrockCodec codec = backend.getPeer().getCodec();
            connection.setSessionProfile(new ProxySessionProfile(codec, codec, codec, null));
            handler = new BackendInitialPacketHandler(connection, backend, "hub", pendingJoins, true,
                    null, null, null, null, null, null, null, null, null, null, null);
            backend.setPacketHandler(handler);
            assertTrue(connection.tryTrackConnectingBackend(backend));
        }

        private void receiveNetworkSettings() {
            handler.handle(new NetworkSettingsPacket());
        }

        private void assertCanJoinAgain() {
            assertEquals(0, pendingJoins.size());
            pendingJoins.register(player, "hub", client.getSocketAddress());
            assertEquals(1, pendingJoins.size());
            channel.finishAndReleaseAll();
            assertEquals(1, pendingJoins.size());
        }
    }

    private static BackendSession backend(EmbeddedChannel channel) {
        BedrockPeer peer = new BedrockPeer(channel, BackendSession::new);
        return new BackendSession(peer, 0);
    }

    private static final class TestClientSession implements ProxyClientSession {
        private ProxySessionProfile profile;
        private ProxyConnection connection;
        private Runnable beforeAddressIsRead = () -> { };
        private final AtomicBoolean connected = new AtomicBoolean(true);

        @Override
        public SocketAddress getSocketAddress() {
            Runnable hook = beforeAddressIsRead;
            beforeAddressIsRead = () -> { };
            hook.run();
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
            return connected.get();
        }

        @Override
        public void sendPacket(BedrockPacket packet) {
        }

        @Override
        public void sendPacketImmediately(BedrockPacket packet) {
        }

        @Override
        public void disconnect(CharSequence reason) {
            connected.set(false);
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
