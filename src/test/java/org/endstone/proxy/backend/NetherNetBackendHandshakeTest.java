package org.endstone.proxy.backend;

import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.nio.NioEventLoopGroup;
import org.cloudburstmc.netty.channel.nethernet.NetherNetChildChannel;
import org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.cloudburstmc.netty.channel.nethernet.config.NetherChannelOption;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPServerSignaling;
import org.cloudburstmc.netty.channel.nethernet.signaling.PongData;
import org.cloudburstmc.netty.util.nethernet.OperatorIdentity;
import org.cloudburstmc.netty.util.nethernet.PlayerInfo;
import org.cloudburstmc.netty.util.nethernet.TokenTrust;
import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.codec.encryption.BedrockEncryptionDecoder;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockClientInitializer;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockServerInitializer;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.ClientCacheStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetherNetBackendHandshakeTest {
    private static final String XUID = "2535000000000001";
    private static final String NAME = "Tester";

    private final NioEventLoopGroup group = new NioEventLoopGroup(2);
    private final CompletableFuture<PlayerInfo> admitted = new CompletableFuture<>();
    private final CompletableFuture<BedrockPacket> lastServerbound = new CompletableFuture<>();
    private NetherNetHTTPServerSignaling signaling;
    private Channel server;
    private Channel client;

    @AfterEach
    void tearDown() throws Exception {
        if (client != null) {
            client.close().sync();
        }
        if (server != null) {
            server.close().sync();
        }
        if (signaling != null) {
            signaling.close();
        }
        group.shutdownGracefully(0, 1, TimeUnit.SECONDS).sync();
    }

    @Test
    void probeReadsTheProtocolAPowerNukkitXStyleBackendAdvertises() throws Exception {
        InetSocketAddress endpoint = serve();

        PongData status = new NetherNetBackendDialer().probe(endpoint);

        assertEquals(Bedrock_v2225.CODEC.getProtocolVersion(), status.protocol());
        assertEquals("1.26.60", status.version());
        assertTrue(new NetherNetBackendDialer().answers(endpoint));
    }

    @Test
    void probeFailsWhereNothingServesNetherNet() throws Exception {
        InetSocketAddress nothing = new InetSocketAddress(InetAddress.getLoopbackAddress(), freePort());
        NetherNetBackendDialer dialer = new NetherNetBackendDialer();

        assertThrows(java.io.IOException.class, () -> dialer.probe(nothing));
        assertFalse(dialer.answers(nothing));
    }

    @Test
    void dialsInAsThePlayerAndReachesLoginSuccessWithoutBedrockEncryption() throws Exception {
        InetSocketAddress endpoint = serve();
        NetherNetBackendDialer dialer = new NetherNetBackendDialer();
        CompletableFuture<BedrockClientSession> session = new CompletableFuture<>();
        CompletableFuture<PlayStatusPacket> loginStatus = new CompletableFuture<>();

        client = new Bootstrap()
                .group(group)
                .channelFactory(dialer.channelFactory())
                .option(NetherChannelOption.NETHER_CLIENT_HANDSHAKE_TIMEOUT_MS, 20_000)
                .option(NetherChannelOption.NETHER_CLIENT_IDENTITY, dialer.identityFor(loginKey(), XUID, NAME))
                .handler(new BedrockClientInitializer() {
                    @Override
                    protected void initSession(BedrockClientSession clientSession) {
                        clientSession.setCodec(Bedrock_v2225.CODEC);
                        clientSession.setPacketHandler(new BedrockPacketHandler() {
                            @Override
                            public PacketSignal handle(NetworkSettingsPacket packet) {
                                clientSession.setCompression(packet.getCompressionAlgorithm());
                                clientSession.sendPacketImmediately(new ClientCacheStatusPacket());
                                return PacketSignal.HANDLED;
                            }

                            @Override
                            public PacketSignal handle(PlayStatusPacket packet) {
                                loginStatus.complete(packet);
                                return PacketSignal.HANDLED;
                            }
                        });
                        session.complete(clientSession);
                    }
                })
                .connect(endpoint)
                .sync()
                .channel();

        PlayerInfo player = admitted.get(10, TimeUnit.SECONDS);
        assertEquals(XUID, player.xuid());
        assertEquals(NAME, player.displayName());

        BedrockClientSession clientSession = session.get(10, TimeUnit.SECONDS);
        assertFalse(BedrockChannelInitializer.isRakNet(client));
        RequestNetworkSettingsPacket request = new RequestNetworkSettingsPacket();
        request.setProtocolVersion(Bedrock_v2225.CODEC.getProtocolVersion());
        clientSession.sendPacketImmediately(request);

        assertEquals(PlayStatusPacket.Status.LOGIN_SUCCESS, loginStatus.get(10, TimeUnit.SECONDS).getStatus());
        assertInstanceOf(ClientCacheStatusPacket.class, lastServerbound.get(10, TimeUnit.SECONDS));
        assertNull(client.pipeline().get(BedrockEncryptionDecoder.class));
    }

    @Test
    void theSessionExistsOnceTheChannelLoopRunsAfterConnect() throws Exception {
        InetSocketAddress endpoint = serve();
        NetherNetBackendDialer dialer = new NetherNetBackendDialer();
        java.util.concurrent.atomic.AtomicReference<BedrockClientSession> created =
                new java.util.concurrent.atomic.AtomicReference<>();

        for (int attempt = 0; attempt < 3; attempt++) {
            created.set(null);
            Channel channel = new Bootstrap()
                    .group(group)
                    .channelFactory(dialer.channelFactory())
                    .option(NetherChannelOption.NETHER_CLIENT_HANDSHAKE_TIMEOUT_MS, 20_000)
                    .option(NetherChannelOption.NETHER_CLIENT_IDENTITY, dialer.identityFor(loginKey(), XUID, NAME + attempt))
                    .handler(new BedrockClientInitializer() {
                        @Override
                        protected void initSession(BedrockClientSession clientSession) {
                            created.set(clientSession);
                        }
                    })
                    .connect(endpoint)
                    .sync()
                    .channel();
            try {
                BedrockClientSession seen = channel.eventLoop().submit(created::get).sync().getNow();
                assertTrue(seen != null, "no Bedrock session after the connect's own loop task ran");
            } finally {
                channel.close().sync();
            }
        }
    }

    @Test
    void eachOfferIsSignedWithThatPlayersLoginKey() throws Exception {
        NetherNetBackendDialer dialer = new NetherNetBackendDialer();

        KeyPair key = loginKey();

        OperatorIdentity first = dialer.identityFor(key, XUID, NAME);
        OperatorIdentity second = dialer.identityFor(loginKey(), "2535000000000002", "Other");

        assertEquals(key.getPublic(), first.publicKey());
        assertFalse(first.publicKey().equals(second.publicKey()));
    }

    private static KeyPair loginKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp384r1"));
        return generator.generateKeyPair();
    }

    private InetSocketAddress serve() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        int port = freePort();
        signaling = new NetherNetHTTPServerSignaling.Builder()
                .setIdentity(OperatorIdentity.generate("backend.test"))
                .setTokenTrust(TokenTrust.ANY)
                .setMotdProvider((host, peer, info) -> new PongData.Builder()
                        .setServerName("PNX")
                        .setProtocol(Bedrock_v2225.CODEC.getProtocolVersion())
                        .setVersion("1.26.60")
                        .build())
                .build();
        server = new ServerBootstrap()
                .group(group)
                .channelFactory(NetherNetChannelFactory.server(signaling))
                .childHandler(new BedrockServerInitializer() {
                    @Override
                    protected void initSession(BedrockServerSession serverSession) {
                        admitted.complete(serverSession.getPeer().getChannel()
                                .attr(NetherNetChildChannel.PLAYER_INFO).get());
                        serverSession.setCodec(Bedrock_v2225.CODEC);
                        serverSession.setPacketHandler(new BedrockPacketHandler() {
                            @Override
                            public PacketSignal handle(RequestNetworkSettingsPacket packet) {
                                NetworkSettingsPacket settings = new NetworkSettingsPacket();
                                settings.setCompressionThreshold(1);
                                settings.setCompressionAlgorithm(PacketCompressionAlgorithm.ZLIB);
                                serverSession.sendPacketImmediately(settings);
                                serverSession.setCompression(PacketCompressionAlgorithm.ZLIB);
                                return PacketSignal.HANDLED;
                            }

                            @Override
                            public PacketSignal handle(ClientCacheStatusPacket packet) {
                                lastServerbound.complete(packet);
                                PlayStatusPacket status = new PlayStatusPacket();
                                status.setStatus(PlayStatusPacket.Status.LOGIN_SUCCESS);
                                serverSession.sendPacket(status);
                                return PacketSignal.HANDLED;
                            }
                        });
                    }
                })
                .bind(new InetSocketAddress(loopback, port))
                .sync()
                .channel();
        return new InetSocketAddress(loopback, port);
    }

    private static int freePort() throws Exception {
        try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return probe.getLocalPort();
        }
    }
}
