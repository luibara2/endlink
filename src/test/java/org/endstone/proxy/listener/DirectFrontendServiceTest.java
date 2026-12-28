package org.endstone.proxy.listener;

import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.data.auth.CertificateChainPayload;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.endstone.proxy.auth.OfflineLoginForge;
import org.endstone.proxy.backend.BackendSession;
import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendAcceptor;
import org.endstone.proxy.frontend.FrontendConnection;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendOpenResult;
import org.endstone.proxy.frontend.FrontendTransport;
import org.endstone.proxy.palette.BackendPaletteStore;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.endstone.proxy.protocol.ProtocolRegistry;
import org.endstone.proxy.resource.BackendPackCache;
import org.endstone.proxy.resource.ProxyResourcePackRegistry;
import org.endstone.proxy.session.ConnectedPlayerRegistry;
import org.jose4j.json.JsonUtil;
import org.jose4j.json.internal.json_simple.JSONObject;
import org.jose4j.jws.JsonWebSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DirectFrontendServiceTest {
    private final DefaultEventLoopGroup eventLoops = new DefaultEventLoopGroup(1);
    private DirectFrontendService service;

    @AfterEach
    void stopRuntime() {
        if (service != null) {
            service.close();
        }
        eventLoops.shutdownGracefully().syncUninterruptibly();
    }

    @Test
    void authenticatedConnectionUsesPrefixedStableBackendIdentityAndCleansUp() throws Exception {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(2);
        AtomicInteger rosterChanges = new AtomicInteger();
        service = service(players, rosterChanges);
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();

        FrontendOpenResult.Accepted accepted = assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), transport)
        );
        DirectFrontendSession session = assertInstanceOf(DirectFrontendSession.class, accepted.connection());

        assertEquals("*Player", session.proxyConnection().clientLogin().authData().displayName());
        assertEquals(ACCOUNT_ID, session.proxyConnection().clientLogin().authData().identity());
        assertEquals("", session.proxyConnection().clientLogin().authData().xuid());
        assertEquals(
                "direct-frontend:java:12345678-1234-5678-9abc-def012345678",
                session.proxyConnection().clientLogin().authData().principalId()
        );
        assertEquals(
                session.proxyConnection().clientLogin().authData().principalId(),
                session.proxyConnection().clientLogin().authData().authorizationId()
        );
        assertEquals("", session.proxyConnection().clientLogin().skinData().get("PlayFabId"));
        assertEquals("play.example:25565", session.proxyConnection().clientLogin().skinData().get("ServerAddress"));
        CertificateChainPayload backendPayload = assertInstanceOf(
                CertificateChainPayload.class,
                session.proxyConnection().backendLogin().getAuthPayload()
        );
        JSONObject backendIdentity = jwtPayload(backendPayload.getChain().get(0));
        @SuppressWarnings("unchecked")
        Map<String, Object> extraData = (Map<String, Object>) backendIdentity.get("extraData");
        assertEquals("", extraData.get("XUID"));
        assertEquals("", backendSkinData(session).get("PlayFabId"));
        assertEquals(1, players.size());
        assertEquals(1, rosterChanges.get());

        accepted.connection().close("test leave");

        assertTrue(transport.disconnected.await(2, TimeUnit.SECONDS));
        assertPlayersEventually(players, 0);
        assertEquals(2, rosterChanges.get());
    }

    @Test
    void claimedPlatformIsOneTheBackendStillRecognises() {
        // A retired BuildPlatform ordinal does not degrade to an unknown value the backend ignores.
        // It fails the whole ConnectionRequest schema, and the backend answers "Connection Request
        // invalid. readNoHeader failed! packetId: 1" and then stops advancing the login - which
        // reads as a malformed packet and cost a long hunt to trace back to one number. Verified
        // live against BDS 1.26.44: 0, 5, 6, 7, 10 and 14 are all refused outright.
        Set<Integer> retired = Set.of(0, 5, 6, 7, 10, 14);
        service = service(new ConnectedPlayerRegistry(2), new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());

        FrontendOpenResult.Accepted accepted = assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), new RecordingTransport())
        );
        DirectFrontendSession session = assertInstanceOf(DirectFrontendSession.class, accepted.connection());

        Object deviceOs = session.proxyConnection().clientLogin().skinData().get("DeviceOS");
        assertInstanceOf(Integer.class, deviceOs);
        assertFalse(retired.contains(deviceOs), "DeviceOS " + deviceOs + " is refused by 1.26.44 backends");
        assertEquals(8, deviceOs, "a direct frontend claims Win32, what a desktop client sends");
    }

    @Test
    void duplicateAuthenticatedAccountIsRejectedWithoutTouchingItsTransport() {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(2);
        service = service(players, new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport firstTransport = new RecordingTransport();
        RecordingTransport duplicateTransport = new RecordingTransport();
        assertInstanceOf(FrontendOpenResult.Accepted.class, acceptor.open(request(ACCOUNT_ID), firstTransport));

        FrontendOpenResult.Rejected rejected = assertInstanceOf(
                FrontendOpenResult.Rejected.class,
                acceptor.open(request(ACCOUNT_ID), duplicateTransport)
        );

        assertEquals(FrontendOpenResult.RejectionCode.DUPLICATE_IDENTITY, rejected.code());
        assertEquals(1, players.size());
        assertEquals(1, duplicateTransport.disconnected.getCount());
    }

    @Test
    void duplicateVisibleNameIsRejectedAcrossFrontendNamespaces() {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(2);
        service = service(players, new AtomicInteger());
        FrontendAcceptor java = service.register(descriptor("java"));
        FrontendAcceptor another = service.register(descriptor("another"));
        assertInstanceOf(FrontendOpenResult.Accepted.class, java.open(request(ACCOUNT_ID), new RecordingTransport()));

        FrontendOpenResult.Rejected rejected = assertInstanceOf(
                FrontendOpenResult.Rejected.class,
                another.open(
                        request(UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee")),
                        new RecordingTransport()
                )
        );

        assertEquals(FrontendOpenResult.RejectionCode.DUPLICATE_IDENTITY, rejected.code());
        assertEquals(1, players.size());
    }

    @Test
    void linkedAccountReachesTheBackendAsTheXboxAccountAndOnlyOnce() throws Exception {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(4);
        service = service(players, new AtomicInteger());
        service.setLoginGate(gate(login -> {
            assertEquals("java", login.frontend());
            assertEquals("*Player", login.name());
            return login.accountId().equals(ACCOUNT_ID) || login.accountId().equals(OTHER_ID)
                    ? java.util.Optional.of(XBOX) : java.util.Optional.empty();
        }, attempt -> org.endstone.proxy.plugin.LoginDecision.allow()));
        FrontendAcceptor acceptor = service.register(descriptor());

        DirectFrontendSession session = assertInstanceOf(DirectFrontendSession.class, assertInstanceOf(
                FrontendOpenResult.Accepted.class, acceptor.open(request(ACCOUNT_ID), new RecordingTransport())
        ).connection());
        var auth = session.proxyConnection().clientLogin().authData();
        assertEquals("Xbox Name", auth.displayName());
        assertEquals("2535400000000001", auth.xuid());
        assertEquals("xbox-live:2535400000000001", auth.principalId());
        assertEquals("Xbox Name", backendSkinData(session).get("ThirdPartyName"));
        assertEquals("Endlink direct frontend java", backendSkinData(session).get("DeviceModel"));
        assertEquals(UUID.nameUUIDFromBytes("endstone-proxy-self-signed:2535400000000001".getBytes(
                java.nio.charset.StandardCharsets.UTF_8)).toString(), backendSkinData(session).get("SelfSignedId"));
        assertEquals("2535400000000001", players.xuidByName("xbox name"));

        FrontendOpenResult.Rejected second = assertInstanceOf(FrontendOpenResult.Rejected.class,
                acceptor.open(request(OTHER_ID), new RecordingTransport()));
        assertEquals(FrontendOpenResult.RejectionCode.DUPLICATE_IDENTITY, second.code());
        assertTrue(second.message().contains("Xbox Name"));
        assertInstanceOf(FrontendOpenResult.Accepted.class, acceptor.open(
                request(UUID.fromString("22345678-1234-5678-9abc-def012345678")), new RecordingTransport()));
        assertEquals(2, players.size());
    }

    @Test
    void failingLinkerRefusesTheLogin() {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(4);
        service = service(players, new AtomicInteger());
        service.setLoginGate(gate(login -> {
            throw new java.io.IOException("store unreadable");
        }, attempt -> org.endstone.proxy.plugin.LoginDecision.allow()));

        FrontendOpenResult.Rejected refused = assertInstanceOf(FrontendOpenResult.Rejected.class,
                service.register(descriptor()).open(request(ACCOUNT_ID), new RecordingTransport()));
        assertEquals(FrontendOpenResult.RejectionCode.LOGIN_REFUSED, refused.code());
        assertEquals(0, players.size());
    }

    @Test
    void banOnEitherLinkedAccountRefusesTheLogin() {
        for (String banned : new String[]{"*Player", "Xbox Name"}) {
            ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(4);
            service = service(players, new AtomicInteger());
            service.setLoginGate(gate(login -> java.util.Optional.of(XBOX), attempt -> attempt.name().equals(banned)
                    ? org.endstone.proxy.plugin.LoginDecision.deny("banned")
                    : org.endstone.proxy.plugin.LoginDecision.allow()));
            FrontendOpenResult.Rejected refused = assertInstanceOf(FrontendOpenResult.Rejected.class,
                    service.register(descriptor()).open(request(ACCOUNT_ID), new RecordingTransport()));
            assertEquals("banned", refused.message());
            assertEquals(0, players.size());
            service.close();
        }
    }

    @Test
    void proxyCapacityIsEnforcedAcrossDirectConnections() {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(1);
        service = service(players, new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), new RecordingTransport())
        );

        FrontendOpenResult.Rejected rejected = assertInstanceOf(
                FrontendOpenResult.Rejected.class,
                acceptor.open(
                        request(UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"), "Another"),
                        new RecordingTransport()
                )
        );

        assertEquals(FrontendOpenResult.RejectionCode.PROXY_FULL, rejected.code());
    }

    @Test
    void serviceShutdownDisconnectsAndUnregistersActiveConnections() throws Exception {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(1);
        service = service(players, new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();
        assertInstanceOf(FrontendOpenResult.Accepted.class, acceptor.open(request(ACCOUNT_ID), transport));

        service.close();

        assertTrue(transport.disconnected.await(2, TimeUnit.SECONDS));
        assertPlayersEventually(players, 0);
        FrontendOpenResult.Rejected rejected = assertInstanceOf(
                FrontendOpenResult.Rejected.class,
                acceptor.open(
                        request(UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee")),
                        new RecordingTransport()
                )
        );
        assertEquals(FrontendOpenResult.RejectionCode.FRONTEND_CLOSED, rejected.code());
    }

    @Test
    void serviceShutdownWaitsForSessionCallbacksToQuiesce() throws Exception {
        service = service(new ConnectedPlayerRegistry(1), new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();
        DirectFrontendSession session = assertInstanceOf(
                DirectFrontendSession.class,
                assertInstanceOf(
                        FrontendOpenResult.Accepted.class,
                        acceptor.open(request(ACCOUNT_ID), transport)
                ).connection()
        );
        CountDownLatch executorBlocked = new CountDownLatch(1);
        CountDownLatch unblockExecutor = new CountDownLatch(1);
        session.executor().execute(() -> {
            executorBlocked.countDown();
            try {
                unblockExecutor.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(executorBlocked.await(2, TimeUnit.SECONDS));
        CountDownLatch closeReturned = new CountDownLatch(1);
        Thread closer = new Thread(() -> {
            service.close();
            closeReturned.countDown();
        });
        closer.start();

        assertFalse(closeReturned.await(150, TimeUnit.MILLISECONDS));
        unblockExecutor.countDown();

        assertTrue(closeReturned.await(2, TimeUnit.SECONDS));
        assertTrue(transport.disconnected.await(2, TimeUnit.SECONDS));
        closer.join();
    }

    @Test
    void transportCanCloseItsAcceptorReentrantlyWithoutWaitingOnItself() throws Exception {
        service = service(new ConnectedPlayerRegistry(1), new AtomicInteger());
        AtomicReference<FrontendAcceptor> acceptorReference = new AtomicReference<>();
        CountDownLatch callbackReturned = new CountDownLatch(1);
        FrontendTransport transport = new FrontendTransport() {
            @Override
            public void sendToFrontend(BedrockPacket packet) {
                ReferenceCountUtil.safeRelease(packet);
            }

            @Override
            public void disconnectFrontend(CharSequence reason) {
                acceptorReference.get().close();
                callbackReturned.countDown();
            }
        };
        FrontendAcceptor acceptor = service.register(descriptor());
        acceptorReference.set(acceptor);
        FrontendConnection connection = assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), transport)
        ).connection();

        connection.close("test complete");

        assertTrue(callbackReturned.await(2, TimeUnit.SECONDS));
        // A later non-callback close is the synchronization barrier for the asynchronous first call.
        acceptor.close();
    }

    @Test
    void acceptorShutdownWaitsForABlockedTransportCallback() throws Exception {
        service = service(new ConnectedPlayerRegistry(1), new AtomicInteger());
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        FrontendTransport transport = new FrontendTransport() {
            @Override
            public void sendToFrontend(BedrockPacket packet) {
                ReferenceCountUtil.safeRelease(packet);
            }

            @Override
            public void disconnectFrontend(CharSequence reason) {
                callbackEntered.countDown();
                try {
                    releaseCallback.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        FrontendAcceptor acceptor = service.register(descriptor());
        FrontendConnection connection = assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), transport)
        ).connection();
        connection.close("test complete");
        assertTrue(callbackEntered.await(2, TimeUnit.SECONDS));
        CountDownLatch closeReturned = new CountDownLatch(1);
        Thread closer = new Thread(() -> {
            acceptor.close();
            closeReturned.countDown();
        });
        closer.start();

        assertFalse(closeReturned.await(150, TimeUnit.MILLISECONDS));
        releaseCallback.countDown();
        assertTrue(closeReturned.await(2, TimeUnit.SECONDS));
        closer.join();
    }

    @Test
    void blockedFrontendTransportDoesNotBlockProxyEventLoops() throws Exception {
        service = service(new ConnectedPlayerRegistry(1), new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        CountDownLatch transportEntered = new CountDownLatch(1);
        CountDownLatch releaseTransport = new CountDownLatch(1);
        FrontendTransport blockingTransport = new FrontendTransport() {
            @Override
            public void sendToFrontend(BedrockPacket packet) {
                transportEntered.countDown();
                try {
                    releaseTransport.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } finally {
                    ReferenceCountUtil.safeRelease(packet);
                }
            }

            @Override
            public void disconnectFrontend(CharSequence reason) {
            }
        };
        DirectFrontendSession session = assertInstanceOf(
                DirectFrontendSession.class,
                assertInstanceOf(
                        FrontendOpenResult.Accepted.class,
                        acceptor.open(request(ACCOUNT_ID), blockingTransport)
                ).connection()
        );
        session.sendPacket(new org.cloudburstmc.protocol.bedrock.packet.ClientCacheMissResponsePacket());
        assertTrue(transportEntered.await(2, TimeUnit.SECONDS));
        CountDownLatch proxyProgressed = new CountDownLatch(1);

        eventLoops.next().execute(proxyProgressed::countDown);

        assertTrue(proxyProgressed.await(2, TimeUnit.SECONDS));
        releaseTransport.countDown();
    }

    @Test
    void throwingRosterCallbackCannotTurnAnAcceptedSessionIntoAZombie() throws Exception {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(1);
        service = service(players, () -> {
            throw new IllegalStateException("broken roster callback");
        });
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();

        FrontendOpenResult.Accepted accepted = assertInstanceOf(
                FrontendOpenResult.Accepted.class,
                acceptor.open(request(ACCOUNT_ID), transport)
        );
        assertEquals(1, players.size());

        accepted.connection().close("test complete");
        assertTrue(transport.disconnected.await(2, TimeUnit.SECONDS));
        assertPlayersEventually(players, 0);
    }

    @Test
    void backendCloseFailureCannotSkipTransportOrRosterCleanup() throws Exception {
        ConnectedPlayerRegistry players = new ConnectedPlayerRegistry(1);
        service = service(players, new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();
        DirectFrontendSession session = assertInstanceOf(
                DirectFrontendSession.class,
                assertInstanceOf(
                        FrontendOpenResult.Accepted.class,
                        acceptor.open(request(ACCOUNT_ID), transport)
                ).connection()
        );
        EmbeddedChannel backendChannel = new EmbeddedChannel();
        BackendSession backend = new BackendSession(new ThrowingClosePeer(backendChannel), 0);
        assertTrue(session.proxyConnection().tryTrackConnectingBackend(backend));
        assertTrue(session.proxyConnection().trySetBackend("test", backend));

        session.close("test complete");

        assertTrue(transport.disconnected.await(2, TimeUnit.SECONDS));
        assertPlayersEventually(players, 0);
        session.closeCompletion().get(2, TimeUnit.SECONDS);
        backendChannel.finishAndReleaseAll();
    }

    @Test
    void overlongCombinedBackendNameIsRejectedWithoutTouchingTransport() {
        service = service(new ConnectedPlayerRegistry(1), new AtomicInteger());
        FrontendAcceptor acceptor = service.register(descriptor());
        RecordingTransport transport = new RecordingTransport();
        FrontendOpenRequest request = new FrontendOpenRequest(
                new AuthenticatedFrontendIdentity(ACCOUNT_ID, "x".repeat(64)),
                InetSocketAddress.createUnresolved("client.example", 25565),
                "play.example:25565",
                "en_US"
        );

        FrontendOpenResult.Rejected rejected = assertInstanceOf(
                FrontendOpenResult.Rejected.class,
                acceptor.open(request, transport)
        );

        assertEquals(FrontendOpenResult.RejectionCode.INVALID_IDENTITY, rejected.code());
        assertEquals(1, transport.disconnected.getCount());
    }

    @Test
    void descriptorMustUseAProtocolPresentInTheProxyRegistry() {
        service = new DirectFrontendService(
                ProtocolRegistry.builder().codec(CanonicalProtocol.V1_21_130).build(),
                ignored -> {
                },
                new OfflineLoginForge(),
                new ConnectedPlayerRegistry(1),
                () -> {
                },
                ProxyResourcePackRegistry.empty(),
                BackendPaletteStore.disabled(),
                BackendPackCache.disabled()
        );

        assertThrows(IllegalArgumentException.class, () -> service.register(descriptor()));
    }

    private DirectFrontendService service(ConnectedPlayerRegistry players, AtomicInteger rosterChanges) {
        return service(players, rosterChanges::incrementAndGet);
    }

    private DirectFrontendService service(ConnectedPlayerRegistry players, Runnable rosterChanged) {
        return new DirectFrontendService(
                ProtocolRegistry.createDefault(),
                ignored -> {
                },
                new OfflineLoginForge(),
                players,
                rosterChanged,
                ProxyResourcePackRegistry.empty(),
                BackendPaletteStore.disabled(),
                BackendPackCache.disabled()
        );
    }

    private static FrontendDescriptor descriptor() {
        return descriptor("java");
    }

    private static FrontendDescriptor descriptor(String id) {
        return new FrontendDescriptor(id, CanonicalProtocol.V1_26_40, "*");
    }

    private static FrontendOpenRequest request(UUID accountId) {
        return request(accountId, "Player");
    }

    private static FrontendOpenRequest request(UUID accountId, String accountName) {
        return new FrontendOpenRequest(
                new AuthenticatedFrontendIdentity(accountId, accountName),
                InetSocketAddress.createUnresolved("client.example", 25565),
                "play.example:25565",
                "en_US"
        );
    }

    private static final UUID OTHER_ID = UUID.fromString("32345678-1234-5678-9abc-def012345678");
    private static final org.endstone.proxy.plugin.LinkedAccount XBOX = new org.endstone.proxy.plugin.LinkedAccount(
            "Xbox Name", UUID.fromString("42345678-1234-5678-9abc-def012345678"), "2535400000000001");

    private static org.endstone.proxy.login.LoginGate gate(org.endstone.proxy.plugin.AccountLinker linker,
                                                           org.endstone.proxy.plugin.LoginCheck check) {
        return new org.endstone.proxy.login.LoginGate(
                org.endstone.proxy.config.MaintenanceConfig.disabled(),
                java.util.List.of(new org.endstone.proxy.plugin.PluginManager.NamedLoginCheck("test", check)),
                (xuid, name) -> false
        ).linkingWith(java.util.List.of(
                new org.endstone.proxy.plugin.PluginManager.NamedAccountLinker("test", linker)));
    }

    private static final UUID ACCOUNT_ID = UUID.fromString("12345678-1234-5678-9abc-def012345678");

    private static JSONObject backendSkinData(DirectFrontendSession session) throws Exception {
        JsonWebSignature clientJwt = new JsonWebSignature();
        clientJwt.setCompactSerialization(session.proxyConnection().backendLogin().getClientJwt());
        return new JSONObject(JsonUtil.parseJson(clientJwt.getUnverifiedPayload()));
    }

    private static JSONObject jwtPayload(String jwt) throws Exception {
        JsonWebSignature signature = new JsonWebSignature();
        signature.setCompactSerialization(jwt);
        return new JSONObject(JsonUtil.parseJson(signature.getUnverifiedPayload()));
    }

    private static final class RecordingTransport implements FrontendTransport {
        private final CountDownLatch disconnected = new CountDownLatch(1);

        @Override
        public void sendToFrontend(BedrockPacket packet) {
            ReferenceCountUtil.safeRelease(packet);
        }

        @Override
        public void disconnectFrontend(CharSequence reason) {
            disconnected.countDown();
        }
    }

    private static final class ThrowingClosePeer extends BedrockPeer {
        private ThrowingClosePeer(EmbeddedChannel channel) {
            super(channel, BackendSession::new);
        }

        @Override
        public void close(CharSequence reason) {
            throw new IllegalStateException("backend closed concurrently");
        }
    }

    private static void assertPlayersEventually(ConnectedPlayerRegistry players, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (players.size() != expected && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(expected, players.size());
    }
}
