package org.endstone.proxy.listener;

import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.DefaultEventExecutor;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.ClientCacheMissResponsePacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.endstone.proxy.frontend.AuthenticatedFrontendIdentity;
import org.endstone.proxy.frontend.FrontendDescriptor;
import org.endstone.proxy.frontend.FrontendOpenRequest;
import org.endstone.proxy.frontend.FrontendTransport;
import org.endstone.proxy.protocol.CanonicalProtocol;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.packet.MobEquipmentPacket;
import org.endstone.proxy.palette.ItemPaletteMapping;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DirectFrontendSessionTest {
    private final DefaultEventExecutor executor = new DefaultEventExecutor();

    @AfterEach
    void stopExecutor() {
        executor.shutdownGracefully().syncUninterruptibly();
    }

    @Test
    void inboundQueueOverflowClosesAndReleasesPackets() throws Exception {
        CountDownLatch unblockExecutor = new CountDownLatch(1);
        CountDownLatch executorBlocked = new CountDownLatch(1);
        CountDownLatch disconnected = new CountDownLatch(1);
        executor.execute(() -> {
            executorBlocked.countDown();
            try {
                unblockExecutor.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(executorBlocked.await(2, TimeUnit.SECONDS));
        DirectFrontendSession session = session(new ReleasingTransport(disconnected), 1, 1);
        ClientCacheMissResponsePacket first = new ClientCacheMissResponsePacket();
        ClientCacheMissResponsePacket overflow = new ClientCacheMissResponsePacket();

        assertTrue(session.sendToProxy(first));
        assertFalse(session.sendToProxy(overflow));
        assertEquals(0, overflow.refCnt(), "an overflowed packet still transfers ownership to Endlink");

        unblockExecutor.countDown();
        assertTrue(disconnected.await(2, TimeUnit.SECONDS));
        assertEquals(0, first.refCnt(), "queued packets are released while the closing session drains");
        assertFalse(session.isOpen());
    }

    @Test
    void packetsSentBeforeHandlerInstallationAreDeliveredInOrder() throws Exception {
        CountDownLatch handled = new CountDownLatch(2);
        List<BedrockPacket> order = Collections.synchronizedList(new ArrayList<>());
        DirectFrontendSession session = session(new ReleasingTransport(new CountDownLatch(0)), 4, 4);
        ClientCacheMissResponsePacket first = new ClientCacheMissResponsePacket();
        ClientCacheMissResponsePacket second = new ClientCacheMissResponsePacket();

        assertTrue(session.sendToProxy(first));
        assertTrue(session.sendToProxy(second));
        session.setPacketHandler(new BedrockPacketHandler() {
            @Override
            public PacketSignal handlePacket(BedrockPacket packet) {
                order.add(packet);
                handled.countDown();
                return PacketSignal.HANDLED;
            }
        });

        assertTrue(handled.await(2, TimeUnit.SECONDS));
        assertEquals(2, order.size());
        assertSame(first, order.get(0));
        assertSame(second, order.get(1));
        assertEquals(0, first.refCnt());
        assertEquals(0, second.refCnt());
        session.disconnect("test complete");
    }

    @Test
    void outboundOwnershipTransfersToTheTransport() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        DirectFrontendSession session = session(new ReleasingTransport(new CountDownLatch(0), received), 4, 4);
        ClientCacheMissResponsePacket packet = new ClientCacheMissResponsePacket();

        session.sendPacket(packet);

        assertTrue(received.await(2, TimeUnit.SECONDS));
        assertEquals(0, packet.refCnt());
        session.disconnect("test complete");
    }

    @Test
    void throwingTransportDoesNotLeakThePacket() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        DirectFrontendSession session = session(new FrontendTransport() {
            @Override
            public void sendToFrontend(BedrockPacket packet) {
                throw new IllegalStateException("broken transport");
            }

            @Override
            public void disconnectFrontend(CharSequence reason) {
                disconnected.countDown();
            }
        }, 4, 4);
        ClientCacheMissResponsePacket packet = new ClientCacheMissResponsePacket();

        session.sendPacket(packet);

        assertTrue(disconnected.await(2, TimeUnit.SECONDS));
        assertEquals(0, packet.refCnt());
        assertFalse(session.isOpen());
    }

    @Test
    void throwingInboundHandlerClosesWithoutLeakingThePacket() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        DirectFrontendSession session = session(new ReleasingTransport(disconnected), 4, 4);
        session.setPacketHandler(new BedrockPacketHandler() {
            @Override
            public PacketSignal handlePacket(BedrockPacket packet) {
                throw new IllegalStateException("broken handler");
            }
        });
        ClientCacheMissResponsePacket packet = new ClientCacheMissResponsePacket();

        assertTrue(session.sendToProxy(packet));

        assertTrue(disconnected.await(2, TimeUnit.SECONDS));
        assertEquals(0, packet.refCnt());
        assertFalse(session.isOpen());
    }

    @Test
    void outboundQueueOverflowClosesAndReleasesQueuedPackets() throws Exception {
        CountDownLatch unblockExecutor = new CountDownLatch(1);
        CountDownLatch executorBlocked = new CountDownLatch(1);
        CountDownLatch disconnected = new CountDownLatch(1);
        executor.execute(() -> {
            executorBlocked.countDown();
            try {
                unblockExecutor.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(executorBlocked.await(2, TimeUnit.SECONDS));
        DirectFrontendSession session = session(new ReleasingTransport(disconnected), 1, 1);
        ClientCacheMissResponsePacket first = new ClientCacheMissResponsePacket();
        ClientCacheMissResponsePacket overflow = new ClientCacheMissResponsePacket();

        session.sendPacket(first);
        session.sendPacket(overflow);

        assertEquals(0, overflow.refCnt());
        unblockExecutor.countDown();
        assertTrue(disconnected.await(2, TimeUnit.SECONDS));
        assertEquals(0, first.refCnt());
        assertFalse(session.isOpen());
    }

    @Test
    void executorRejectionClosesAndReleasesTheInboundPacket() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        DirectFrontendSession session = session(new ReleasingTransport(disconnected), 4, 4);
        executor.shutdownGracefully().syncUninterruptibly();
        ClientCacheMissResponsePacket packet = new ClientCacheMissResponsePacket();

        assertFalse(session.sendToProxy(packet));

        assertTrue(disconnected.await(2, TimeUnit.SECONDS));
        assertEquals(0, packet.refCnt());
        assertFalse(session.isOpen());
    }

    @Test
    void itemsFromAFrontendAreRenumberedForTheCurrentBackend() throws Exception {
        CountDownLatch handled = new CountDownLatch(1);
        DirectFrontendSession session = session(new ReleasingTransport(new CountDownLatch(0)), 4, 4);
        ItemDefinition clientApple = new SimpleItemDefinition("minecraft:apple", 981, false);
        ItemDefinition backendApple = new SimpleItemDefinition("minecraft:apple", 878, false);
        session.codecHelper().setItemDefinitions(ItemPaletteMapping
                .between(List.of(backendApple), List.of(clientApple))
                .clientSide());
        MobEquipmentPacket packet = new MobEquipmentPacket();
        packet.setItem(ItemData.builder().definition(clientApple).count(5).build());

        session.setPacketHandler(new BedrockPacketHandler() {
            @Override
            public PacketSignal handlePacket(BedrockPacket received) {
                handled.countDown();
                return PacketSignal.HANDLED;
            }
        });
        assertTrue(session.sendToProxy(packet));

        assertTrue(handled.await(2, TimeUnit.SECONDS));
        assertEquals(878, packet.getItem().getDefinition().getRuntimeId());
        assertEquals(5, packet.getItem().getCount());
    }

    private DirectFrontendSession session(FrontendTransport transport, int inbound, int outbound) {
        FrontendDescriptor descriptor = new FrontendDescriptor("java", CanonicalProtocol.V1_26_40, "*");
        FrontendOpenRequest request = new FrontendOpenRequest(
                new AuthenticatedFrontendIdentity(UUID.randomUUID(), "Player"),
                InetSocketAddress.createUnresolved("client.example", 25565),
                "play.example:25565",
                "en_US"
        );
        return new DirectFrontendSession(descriptor, request, transport, executor, ignored -> {
        }, inbound, outbound);
    }

    private static final class ReleasingTransport implements FrontendTransport {
        private final CountDownLatch disconnected;
        private final CountDownLatch received;

        private ReleasingTransport(CountDownLatch disconnected) {
            this(disconnected, new CountDownLatch(0));
        }

        private ReleasingTransport(CountDownLatch disconnected, CountDownLatch received) {
            this.disconnected = disconnected;
            this.received = received;
        }

        @Override
        public void sendToFrontend(BedrockPacket packet) {
            ReferenceCountUtil.safeRelease(packet);
            received.countDown();
        }

        @Override
        public void disconnectFrontend(CharSequence reason) {
            disconnected.countDown();
        }
    }
}
