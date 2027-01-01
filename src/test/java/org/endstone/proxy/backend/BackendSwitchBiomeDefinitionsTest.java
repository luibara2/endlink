package org.endstone.proxy.backend;

import org.cloudburstmc.protocol.common.util.VarInts;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitions;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitionData;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBuf;
import java.util.Map;
import java.util.HashMap;
import java.awt.Color;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.EventExecutor;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.BiomeDefinitionListPacket;
import org.endstone.proxy.listener.ListenerSession;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.protocol.PacketTranslator;
import org.endstone.proxy.protocol.TranslationContext;
import org.endstone.proxy.session.ProxyClientSession;
import org.endstone.proxy.session.ProxySessionProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BackendSwitchBiomeDefinitionsTest {
    private final List<EmbeddedChannel> channels = new ArrayList<>();
    private final List<BedrockPacket> sent = new ArrayList<>();
    private final BedrockCodec codec = CanonicalProtocol.newest().codec();

    @AfterEach
    void close() {
        channels.forEach(EmbeddedChannel::finishAndReleaseAll);
    }

    @Test
    void everyBackendsBiomeListReachesTheClientWithoutClashingIds() {
        ProxyConnection connection = connectionFor(bedrockClient());
        backend(connection, "first", true).handlePacket(biomes("first:red", 30000));
        backend(connection, "second", false).handlePacket(biomes("second:green", 30000));

        assertEquals(List.of(Map.of("first:red", 30000), Map.of("second:green", 30001)), biomeIdsSent());
    }

    @Test
    void aBiomeWhoseIdMovedHasItInTheChunksToo() {
        ProxyConnection connection = connectionFor(bedrockClient());
        backend(connection, "first", true).handlePacket(biomes("first:red", 30000));
        BackendRelayPacketHandler second = backend(connection, "second", false);
        second.handlePacket(biomes("second:green", 30000));
        LevelChunkPacket chunk = new LevelChunkPacket();
        chunk.setRequestSubChunks(true);
        chunk.setData(singleBiomeSection(30000));
        second.handlePacket(chunk);

        assertEquals(singleBiomeSection(30001), chunk.getData());
    }

    @Test
    void aDirectFrontendGetsTheListsAsTheBackendsSentThem() {
        ProxyConnection connection = connectionFor(new RecordingDirectClient(sent, channel().eventLoop()));
        backend(connection, "first", true).handlePacket(biomes("first:red", 30000));
        backend(connection, "second", false).handlePacket(biomes("second:green", 30000));

        assertEquals(List.of(Map.of("first:red", 30000), Map.of("second:green", 30000)), biomeIdsSent());
    }

    private static BiomeDefinitionListPacket biomes(String name, int id) {
        BiomeDefinitionListPacket packet = new BiomeDefinitionListPacket();
        packet.setBiomes(new BiomeDefinitions(Map.of(name, new BiomeDefinitionData(
                id, 0.5f, 0.5f, 0, 0, 0, Color.BLUE, true, List.of("plains"), null))));
        return packet;
    }

    private static ByteBuf singleBiomeSection(int id) {
        ByteBuf data = Unpooled.buffer();
        data.writeByte(1);
        VarInts.writeInt(data, id);
        data.writeByte(255);
        data.writeByte(0);
        return data;
    }

    private List<Map<String, Integer>> biomeIdsSent() {
        return sent.stream()
                .filter(BiomeDefinitionListPacket.class::isInstance)
                .map(packet -> {
                    Map<String, Integer> ids = new HashMap<>();
                    ((BiomeDefinitionListPacket) packet).getBiomes().getDefinitions()
                            .forEach((name, biome) -> ids.put(name, biome.getId()));
                    return ids;
                })
                .toList();
    }

    private ProxyConnection connectionFor(ProxyClientSession client) {
        ProxyConnection connection = new ProxyConnection(client, null, null, null, null, null, null);
        connection.setSessionProfile(new ProxySessionProfile(codec, codec, codec, new PassThroughTranslator()));
        client.setProxyConnection(connection);
        return connection;
    }

    private BackendRelayPacketHandler backend(ProxyConnection connection, String name, boolean first) {
        BackendSession backend = new BackendSession(
                new BedrockPeer(channel(new BedrockPacketCodec_v3()), BackendSession::new), 0);
        backend.setCodec(codec);
        backend.setConnection(connection);
        assertTrue(connection.tryTrackConnectingBackend(backend));
        if (first) {
            assertTrue(connection.trySetBackend(name, backend));
        } else {
            connection.replaceBackend(name, backend);
        }
        return new BackendRelayPacketHandler(connection, backend, name, null, null, null, null, null, null, null,
                null, null);
    }

    private EmbeddedChannel channel(io.netty.channel.ChannelHandler... handlers) {
        EmbeddedChannel channel = new EmbeddedChannel(handlers);
        channels.add(channel);
        return channel;
    }

    private ListenerSession bedrockClient() {
        BedrockPeer peer = new BedrockPeer(channel(), BackendSession::new) {
            @Override
            public void sendPacket(int senderClientId, int targetClientId, BedrockPacket packet) {
                sent.add(packet);
            }
        };
        return new ListenerSession(peer, 0, session -> {
        });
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

    private static final class RecordingDirectClient implements ProxyClientSession {
        private final EventExecutor executor;
        private final List<BedrockPacket> sent;
        private ProxySessionProfile profile;
        private ProxyConnection connection;

        RecordingDirectClient(List<BedrockPacket> sent, EventExecutor executor) {
            this.sent = sent;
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
