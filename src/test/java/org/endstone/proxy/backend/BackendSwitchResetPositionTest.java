package org.endstone.proxy.backend;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.ChangeDimensionPacket;
import org.cloudburstmc.protocol.bedrock.packet.MovePlayerPacket;
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where a backend switch leaves the player when the backend places them during the reset.
 *
 * <p>Taken from a real switch onto a PowerNukkitX 3.0.5 backend: StartGame said y=32769.62 (the
 * staging point it gives a player with no saved position), then {@code Respawn(SERVER_READY)} at
 * (0, 1.62, 0) and a teleport to the real spawn - all inside the reset window, all suppressed. The
 * client was landed at the staging point and sat on "Building terrain" for good.</p>
 */
final class BackendSwitchResetPositionTest {
    private static final long BACKEND_PLAYER = 318;
    private static final Vector3f STAGING = Vector3f.from(0.64f, 32769.62f, 0f);

    private final EmbeddedChannel clientChannel = new EmbeddedChannel();
    private final EmbeddedChannel backendChannel = new EmbeddedChannel();

    @AfterEach
    void close() {
        clientChannel.finishAndReleaseAll();
        backendChannel.finishAndReleaseAll();
    }

    @Test
    void theTargetDimensionUsesTheRespawnPositionNotTheStagingPoint() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);

        reset.rememberBackendPosition(connectionOf(client), Vector3f.from(0f, 1.62f, 0f), null, "respawn");
        client.sent.clear();
        reset.handleDimensionChangeSuccess(connectionOf(client));

        ChangeDimensionPacket change = last(client.sent, ChangeDimensionPacket.class);
        assertEquals(Vector3f.from(0f, 1.62f, 0f), change.getPosition());
    }

    @Test
    void completionLandsThePlayerWhereTheBackendLastTeleportedThem() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);

        reset.rememberBackendPosition(connection, Vector3f.from(0f, 1.62f, 0f), null, "respawn");
        reset.handleDimensionChangeSuccess(connection);
        reset.rememberBackendPosition(connection, Vector3f.from(-0.5f, 17.62f, -0.5f),
                Vector3f.from(10f, 90f, 90f), "move");
        client.sent.clear();
        reset.handleDimensionChangeSuccess(connection);

        assertFalse(reset.isActive());
        MovePlayerPacket move = last(client.sent, MovePlayerPacket.class);
        assertEquals(Vector3f.from(-0.5f, 17.62f, -0.5f), move.getPosition());
        assertEquals(Vector3f.from(10f, 90f, 90f), move.getRotation());
    }

    @Test
    void aPositionAfterCompletionIsIgnored() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        reset.handleDimensionChangeSuccess(connection);
        reset.handleDimensionChangeSuccess(connection);
        client.sent.clear();

        // Live movement after the reset goes straight through; the reset must not act on it.
        reset.rememberBackendPosition(connection, Vector3f.from(5f, 5f, 5f), null, "move");

        assertEquals(List.of(), client.sent);
    }

    @Test
    void theFirstStepTimeoutDoesNotCutTheSecondStepShort() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        reset.handleDimensionChangeSuccess(connection);

        reset.onAckTimeout(connection, false);
        assertTrue(reset.isActive());

        runOut(reset, connection, true);
        assertFalse(reset.isActive());
    }

    @Test
    void aSilentClientIsNotPushedOnAfterTheFirstWait() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        int first = last(client.sent, ChangeDimensionPacket.class).getLoadingScreenId();
        client.sent.clear();

        for (int wait = 0; wait < BackendSwitchReset.MAX_EXTRA_WAITS; wait++) {
            reset.onAckTimeout(connection, false);
            assertEquals(List.of(), client.sent);
        }
        reset.handleLoadingScreen(connection, end(first));
        last(client.sent, ChangeDimensionPacket.class);
        client.sent.clear();

        for (int wait = 0; wait < BackendSwitchReset.MAX_EXTRA_WAITS; wait++) {
            reset.onAckTimeout(connection, true);
            assertEquals(List.of(), client.sent);
            assertTrue(reset.isActive());
        }
        reset.handleLoadingScreen(connection, end(first + 1));
        assertFalse(reset.isActive());
    }

    private static void runOut(BackendSwitchReset reset, ProxyConnection connection, boolean secondStep) {
        for (int wait = 0; wait <= BackendSwitchReset.MAX_EXTRA_WAITS; wait++) {
            reset.onAckTimeout(connection, secondStep);
        }
    }

    @Test
    void aClientThatNeverAcknowledgesIsMovedThroughBothSteps() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);

        runOut(reset, connection, false);
        assertTrue(reset.isActive());
        runOut(reset, connection, true);

        assertFalse(reset.isActive());
    }

    @Test
    void anAnswerToAnEarlierSwitchDoesNotCountForThisOne() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset earlier = startReset(client);
        int earlierId = last(client.sent, ChangeDimensionPacket.class).getLoadingScreenId();
        earlier.abandon(connectionOf(client));
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        client.sent.clear();

        reset.handleLoadingScreen(connection, end(earlierId));
        assertEquals(List.of(), client.sent);

        reset.handleLoadingScreen(connection, end(earlierId + 1));
        last(client.sent, ChangeDimensionPacket.class);
        reset.handleLoadingScreen(connection, end(earlierId + 1));
        assertFalse(reset.isActive());
    }

    @Test
    void aSlowClientThatIsAnsweringGetsMoreTimeUpToALimit() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        var started = end(last(client.sent, ChangeDimensionPacket.class).getLoadingScreenId());
        started.setType(org.cloudburstmc.protocol.bedrock.data.ServerboundLoadingScreenPacketType.START_LOADING_SCREEN);
        reset.handleLoadingScreen(connection, started);
        client.sent.clear();

        for (int wait = 0; wait < BackendSwitchReset.MAX_EXTRA_WAITS; wait++) {
            reset.onAckTimeout(connection, false);
            assertEquals(List.of(), client.sent);
        }
        reset.onAckTimeout(connection, false);
        last(client.sent, ChangeDimensionPacket.class);
        runOut(reset, connection, true);

        assertFalse(reset.isActive());
    }

    @Test
    void aSwitchEndsQuietlyWhenThePlayerHasLeft() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        client.sent.clear();
        client.connected = false;

        reset.onAckTimeout(connectionOf(client), false);

        assertFalse(reset.isActive());
        assertEquals(List.of(), client.sent);
    }

    @Test
    void aNewSwitchStopsTheOneStillWaitingForItsFirstAnswer() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset earlier = startReset(client);
        ProxyConnection connection = connectionOf(client);
        int fakeDimension = last(client.sent, ChangeDimensionPacket.class).getDimension();
        connection.addDeferredSwitchPlayerState(new MovePlayerPacket());
        client.sent.clear();

        BackendSwitchReset reset = startReset(connection);

        assertFalse(earlier.isActive());
        assertEquals(0, connection.playerDimensionId());
        assertEquals(List.of(), connection.drainDeferredSwitchPlayerState());
        List<ChangeDimensionPacket> changes = dimensionChanges(client);
        assertEquals(1, changes.size());
        assertEquals(0, changes.get(0).getDimension());
        assertTrue(fakeDimension != changes.get(0).getDimension());
        MovePlayerPacket buffered = new MovePlayerPacket();
        connection.addDeferredSwitchWorldState(buffered);
        client.sent.clear();

        runOut(earlier, connection, false);
        runOut(earlier, connection, true);
        assertEquals(List.of(), client.sent);
        assertTrue(reset.isActive());

        reset.handleDimensionChangeSuccess(connection);
        assertFalse(reset.isActive());
        assertTrue(client.sent.contains(buffered));
        assertEquals(List.of(), dimensionChanges(client));
    }

    @Test
    void aNewSwitchStopsTheOneStillWaitingForItsSecondAnswer() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset earlier = startReset(client);
        ProxyConnection connection = connectionOf(client);
        earlier.handleDimensionChangeSuccess(connection);
        client.sent.clear();

        BackendSwitchReset reset = startReset(connection);

        assertFalse(earlier.isActive());
        assertTrue(dimensionChanges(client).get(0).getDimension() != 0);
        client.sent.clear();
        runOut(earlier, connection, true);
        assertEquals(List.of(), client.sent);
        assertTrue(reset.isActive());

        reset.handleDimensionChangeSuccess(connection);
        assertEquals(0, last(client.sent, ChangeDimensionPacket.class).getDimension());
        reset.handleDimensionChangeSuccess(connection);
        assertFalse(reset.isActive());
        assertEquals(0, connection.playerDimensionId());
    }

    @Test
    void anAbandonedSwitchRemembersTheDimensionTheClientWasSentTo() {
        RecordingClient client = new RecordingClient(clientChannel.eventLoop());
        BackendSwitchReset reset = startReset(client);
        ProxyConnection connection = connectionOf(client);
        int fakeDimension = last(client.sent, ChangeDimensionPacket.class).getDimension();

        reset.abandon(connection);

        assertEquals(fakeDimension, connection.playerDimensionId());
    }

    private static List<ChangeDimensionPacket> dimensionChanges(RecordingClient client) {
        return client.sent.stream()
                .filter(ChangeDimensionPacket.class::isInstance)
                .map(ChangeDimensionPacket.class::cast)
                .toList();
    }

    private static org.cloudburstmc.protocol.bedrock.packet.ServerboundLoadingScreenPacket end(int id) {
        var packet = new org.cloudburstmc.protocol.bedrock.packet.ServerboundLoadingScreenPacket();
        packet.setType(org.cloudburstmc.protocol.bedrock.data.ServerboundLoadingScreenPacketType.END_LOADING_SCREEN);
        packet.setLoadingScreenId(id);
        return packet;
    }

    private final java.util.Map<RecordingClient, ProxyConnection> connections = new java.util.HashMap<>();

    private ProxyConnection connectionOf(RecordingClient client) {
        return connections.get(client);
    }

    private BackendSwitchReset startReset(RecordingClient client) {
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null);
        BedrockCodec codec = CanonicalProtocol.newest().codec();
        connection.setSessionProfile(new ProxySessionProfile(codec, codec, codec, null));
        connection.setBackendPlayerRuntimeEntityId(BACKEND_PLAYER);
        connections.put(client, connection);
        return startReset(connection);
    }

    private BackendSwitchReset startReset(ProxyConnection connection) {
        BackendSession backend = new BackendSession(new BedrockPeer(backendChannel, BackendSession::new), 0);
        StartGamePacket startGame = new StartGamePacket();
        startGame.setDimensionId(0);
        startGame.setPlayerPosition(STAGING);
        startGame.setRotation(Vector2f.ZERO);
        return BackendSwitchReset.start(connection, backend, "survival", 0, startGame);
    }

    private static <T extends BedrockPacket> T last(List<BedrockPacket> packets, Class<T> type) {
        for (int i = packets.size() - 1; i >= 0; i--) {
            if (type.isInstance(packets.get(i))) {
                return type.cast(packets.get(i));
            }
        }
        throw new AssertionError("no " + type.getSimpleName() + " was sent in " + packets);
    }

    private static final class RecordingClient implements ProxyClientSession {
        private final EventExecutor executor;
        private final List<BedrockPacket> sent = new ArrayList<>();
        private ProxySessionProfile profile;
        private ProxyConnection connection;
        private boolean connected = true;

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
            return connected;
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
