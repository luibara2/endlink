package org.endstone.proxy.plugin;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockServerInitializer;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.endstone.proxy.config.ProxyConfig;
import org.endstone.proxy.listener.ListenerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Traffic listeners see a client from its first packet, with no login and no backend. */
class TrafficTapTest {

    private static final byte[] REQUEST_NETWORK_SETTINGS_BATCH = {0x06, (byte) 0xc1, 0x01, 0x00, 0x00, 0x08, (byte) 0xb1};

    private PluginManager manager;

    @BeforeEach
    void installRecorder() throws Exception {
        TrafficPlugin.events.clear();
        TrafficPlugin.closed.clear();
        Path plugins = Files.createTempDirectory("endlink-plugins");
        writeAddonJar(plugins.resolve("Traffic.jar"), "Traffic", TrafficPlugin.class);
        manager = new PluginManager(plugins, ProxyConfig.from(new Properties()));
        manager.enableAll();
        PluginHooks.install(manager);
    }

    @AfterEach
    void forgetAddons() {
        manager.disableAll();
        PluginHooks.clear();
    }

    @Test
    void aClientThatNeverLogsInIsSeenInBothDirectionsAndClosed() {
        List<ListenerSession> sessions = new ArrayList<>();
        List<BedrockPacket> handled = new ArrayList<>();
        EmbeddedChannel channel = channel(sessions, handled);
        assertTrue(PluginHooks.hasTrafficListeners());
        assertNotNull(channel.pipeline().get(TrafficTap.NAME));

        channel.writeInbound(Unpooled.wrappedBuffer(REQUEST_NETWORK_SETTINGS_BATCH));
        channel.runPendingTasks();
        assertEquals(1, handled.size(), "the tap must not swallow the packet");

        PlayStatusPacket status = new PlayStatusPacket();
        status.setStatus(PlayStatusPacket.Status.LOGIN_SUCCESS);
        sessions.get(0).sendPacketImmediately(status);
        ByteBuf written = channel.readOutbound();
        assertNotNull(written, "the tap must not swallow outbound packets");
        written.release();

        assertEquals(2, TrafficPlugin.events.size());
        Seen inbound = TrafficPlugin.events.get(0);
        assertEquals(TrafficEvent.Direction.CLIENT_TO_PROXY, inbound.direction);
        assertEquals(0xc1, inbound.packetId);
        assertEquals("RequestNetworkSettingsPacket", inbound.packetName);
        assertNull(inbound.player, "no player before login");
        assertArrayEquals(new byte[]{(byte) 0xc1, 0x01, 0x00, 0x00, 0x08, (byte) 0xb1}, inbound.raw);
        assertEquals(sessions.get(0).connectionId(), inbound.connectionId);

        Seen outbound = TrafficPlugin.events.get(1);
        assertEquals(TrafficEvent.Direction.PROXY_TO_CLIENT, outbound.direction);
        assertEquals(0x02, outbound.packetId);
        assertEquals("PlayStatusPacket", outbound.packetName);
        assertEquals(0x02, outbound.raw[0]);
        assertEquals(inbound.connectionId, outbound.connectionId);

        channel.close();
        channel.runPendingTasks();
        assertEquals(List.of(inbound.connectionId), TrafficPlugin.closed);
        channel.finishAndReleaseAll();
    }

    @Test
    void connectionIdsAreDistinct() {
        List<ListenerSession> sessions = new ArrayList<>();
        EmbeddedChannel first = channel(sessions, new ArrayList<>());
        EmbeddedChannel second = channel(sessions, new ArrayList<>());
        assertTrue(sessions.get(0).connectionId() != sessions.get(1).connectionId());
        first.finishAndReleaseAll();
        second.finishAndReleaseAll();
    }

    private static EmbeddedChannel channel(List<ListenerSession> sessions, List<BedrockPacket> handled) {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast(new BedrockServerInitializer() {
            @Override
            public BedrockServerSession createSession0(BedrockPeer peer, int subClientId) {
                return new ListenerSession(peer, subClientId, session -> {
                });
            }

            @Override
            protected void initSession(BedrockServerSession session) {
                ListenerSession listenerSession = (ListenerSession) session;
                sessions.add(listenerSession);
                TrafficTap.installClient(listenerSession);
                session.setPacketHandler(new BedrockPacketHandler() {
                    @Override
                    public PacketSignal handlePacket(BedrockPacket packet) {
                        handled.add(packet);
                        return PacketSignal.HANDLED;
                    }
                });
            }
        });
        channel.pipeline().fireChannelActive();
        return channel;
    }

    private static void writeAddonJar(Path jarPath, String name, Class<?> pluginClass) throws IOException {
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            jar.putNextEntry(new JarEntry("endlink-plugin.properties"));
            jar.write(("name=" + name + "\nmain=" + pluginClass.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            for (Class<?> type : List.of(pluginClass, Seen.class)) {
                String classResource = type.getName().replace('.', '/') + ".class";
                jar.putNextEntry(new JarEntry(classResource));
                try (InputStream input = type.getClassLoader().getResourceAsStream(classResource)) {
                    if (input == null) {
                        throw new IOException("Could not read " + classResource);
                    }
                    input.transferTo(jar);
                }
                jar.closeEntry();
            }
        }
    }

    record Seen(long connectionId, TrafficEvent.Direction direction, int packetId, String packetName,
                ProxyPlayer player, byte[] raw) {
    }

    public static final class TrafficPlugin implements EndlinkPlugin {
        static final List<Seen> events = new CopyOnWriteArrayList<>();
        static final List<Long> closed = new CopyOnWriteArrayList<>();

        @Override
        public void onEnable(PluginContext context) {
            context.addTrafficListener(new TrafficListener() {
                @Override
                public void packet(TrafficEvent event) {
                    events.add(new Seen(event.connectionId(), event.direction(), event.packetId(),
                            event.packetName(), event.player(), event.rawPayload()));
                }

                @Override
                public void closed(long connectionId, String clientAddress, ProxyPlayer player, String reason) {
                    closed.add(connectionId);
                }
            });
        }
    }
}
