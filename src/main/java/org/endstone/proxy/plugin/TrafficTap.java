package org.endstone.proxy.plugin;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockPacketDefinition;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.packet.UnknownPacket;
import org.cloudburstmc.protocol.common.util.VarInts;
import org.endstone.proxy.backend.ProxyConnection;
import org.endstone.proxy.listener.ListenerSession;

/**
 * Feeds {@link TrafficListener}s from a connection's pipeline.
 *
 * <p>Sits directly in front of the packet codec, where every packet passes one at a time and in
 * plain bytes: inbound after decryption, decompression and batch splitting but before decoding,
 * outbound right after encoding. So nothing the proxy does with a packet — dropping it, answering
 * it itself, failing to decode it — keeps it from being seen. With no traffic listener registered
 * it costs one volatile read per packet.</p>
 */
public final class TrafficTap extends ChannelDuplexHandler {
    public static final String NAME = "endlink-traffic-tap";

    private final ListenerSession client;
    private final ProxyConnection backendConnection;
    private final String backendName;
    private BedrockPacketCodec packetCodec;
    private BedrockCodec namedCodec;
    private String[] names;

    private TrafficTap(ListenerSession client, ProxyConnection backendConnection, String backendName) {
        this.client = client;
        this.backendConnection = backendConnection;
        this.backendName = backendName;
    }

    /** Taps the client leg of {@code session}. */
    public static void installClient(ListenerSession session) {
        install(session.getPeer().getChannel(), new TrafficTap(session, null, null));
    }

    /** Taps a backend leg opened for {@code connection}. */
    public static void installBackend(Channel channel, ProxyConnection connection, String backendName) {
        install(channel, new TrafficTap(null, connection, backendName));
    }

    private static void install(Channel channel, TrafficTap tap) {
        if (channel.pipeline().get(NAME) == null && channel.pipeline().get(BedrockPacketCodec.NAME) != null) {
            channel.pipeline().addBefore(BedrockPacketCodec.NAME, NAME, tap);
        }
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        packetCodec = ctx.pipeline().get(BedrockPacketCodec.class);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ByteBuf buffer && PluginHooks.hasTrafficListeners()) {
            int packetId = readPacketId(buffer);
            dispatch(client != null ? TrafficEvent.Direction.CLIENT_TO_PROXY : TrafficEvent.Direction.BACKEND_TO_PROXY,
                    packetId, nameOf(packetId), buffer);
        }
        super.channelRead(ctx, msg);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof BedrockPacketWrapper wrapper && PluginHooks.hasTrafficListeners()) {
            ByteBuf buffer = wrapper.getPacketBuffer();
            int packetId = buffer != null ? readPacketId(buffer) : wrapper.getPacketId();
            String packetName = wrapper.getPacket() != null && !(wrapper.getPacket() instanceof UnknownPacket)
                    ? wrapper.getPacket().getClass().getSimpleName()
                    : nameOf(packetId);
            dispatch(client != null ? TrafficEvent.Direction.PROXY_TO_CLIENT : TrafficEvent.Direction.PROXY_TO_BACKEND,
                    packetId, packetName, buffer);
        }
        super.write(ctx, msg, promise);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        if (client != null && PluginHooks.hasTrafficListeners()) {
            ProxyConnection connection = client.proxyConnection();
            CharSequence reason = client.getDisconnectReason();
            PluginHooks.trafficClosed(client.connectionId(), clientAddress(connection),
                    connection != null ? connection.pluginPlayer() : null, reason == null ? "" : reason.toString());
        }
        super.channelInactive(ctx);
    }

    private void dispatch(TrafficEvent.Direction direction, int packetId, String packetName, ByteBuf buffer) {
        try {
            ProxyConnection connection = client != null ? client.proxyConnection() : backendConnection;
            long connectionId = client != null ? client.connectionId() : connection.clientSession().connectionId();
            String backend = client != null ? (connection != null ? connection.backendName() : null) : backendName;
            BedrockCodec codec = packetCodec != null ? packetCodec.getCodec() : null;
            PluginHooks.traffic(new TrafficEvent(connectionId, clientAddress(connection),
                    connection != null ? connection.pluginPlayer() : null, direction, backend, packetId, packetName,
                    codec != null ? codec.getProtocolVersion() : -1, buffer));
        } catch (Throwable throwable) {
            System.out.printf("Traffic tap failed on %s packet id=%d: %s%n", direction, packetId, throwable);
        }
    }

    private String clientAddress(ProxyConnection connection) {
        if (connection != null) {
            return String.valueOf(connection.clientAddress());
        }
        return client != null ? String.valueOf(client.getSocketAddress()) : "";
    }

    private static int readPacketId(ByteBuf buffer) {
        if (buffer == null || !buffer.isReadable()) {
            return -1;
        }
        try {
            // Every RakNet version this proxy accepts uses the v3 header: a varint with the id in its
            // low ten bits and the sub-client ids above.
            return VarInts.readUnsignedInt(buffer.duplicate()) & 0x3ff;
        } catch (RuntimeException malformed) {
            return -1;
        }
    }

    /** The packet class name for an id under the connection's current codec, cached per codec. */
    private String nameOf(int packetId) {
        if (packetId < 0) {
            return "Malformed";
        }
        BedrockCodec codec = packetCodec != null ? packetCodec.getCodec() : null;
        if (codec == null) {
            return "Unknown" + packetId;
        }
        if (codec != namedCodec) {
            namedCodec = codec;
            names = new String[1024];
        }
        String name = names[packetId];
        if (name == null) {
            BedrockPacketDefinition<?> definition = codec.getPacketDefinition(packetId);
            name = definition != null ? definition.getFactory().get().getClass().getSimpleName() : "Unknown" + packetId;
            names[packetId] = name;
        }
        return name;
    }
}
